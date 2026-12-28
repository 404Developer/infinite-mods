local function repeatPackets()
    local radios={}
    for _,side in ipairs(peripheral.getNames()) do
        if peripheral.getType(side)=="modem" then
            local modem=peripheral.wrap(side)
            radios[#radios+1]={modem,modem.isOpen(rednet.CHANNEL_REPEAT)}
            modem.open(rednet.CHANNEL_REPEAT)
        end
    end
    if #radios==0 then
        print("No modems found.")
        print("Attach a Link Port or Radio")
        return
    end
    print(#radios..(#radios==1 and " modem found." or " modems found."))
    print("Repeating messages. Stop to end.")
    local forwarded=0
    local function progress()
        local _,row=term.getCursorPos()
        term.setCursorPos(1,row)
        term.clearLine()
        local text=forwarded..(forwarded==1 and " message repeated." or " messages repeated.")
        term.write(text:sub(1,(term.getSize())))
    end
    progress()
    -- Forget an ID after thirty seconds. A busy relay shouldn't reserve a
    -- separate computer timer for every packet that crosses it.
    local seen,expires,head,tail={},{},1,0
    local function nextPacket(packet)
        local id=packet.nMessageID
        local now=os.clock()
        while head<=tail and seen[expires[head]]<=now do
            seen[expires[head]]=nil
            expires[head]=nil
            head=head+1
        end
        if id~=id or seen[id] then return false end
        tail=tail+1
        expires[tail]=id
        seen[id]=now+30
        return true
    end
    local ok,err=pcall(function()
        while true do
            local _,side,channel,reply,packet=os.pullEvent("modem_message")
            if channel==rednet.CHANNEL_REPEAT and type(packet)=="table" and type(packet.nMessageID)=="number"
                and type(packet.nRecipient)=="number" and math.abs(packet.nRecipient)<math.huge
                and nextPacket(packet) then
                local dest=packet.nRecipient
                if dest~=rednet.CHANNEL_BROADCAST then dest=dest%rednet.MAX_ID_CHANNELS end
                for _,radio in ipairs(radios) do
                    radio[1].transmit(rednet.CHANNEL_REPEAT,reply,packet)
                    radio[1].transmit(dest,reply,packet)
                end
                forwarded=forwarded+1
                progress()
            end
        end
    end)
    for _,radio in ipairs(radios) do if not radio[2] then pcall(radio[1].close,rednet.CHANNEL_REPEAT) end end
    print()
    if not ok then error(err,0) end
end
return repeatPackets()
