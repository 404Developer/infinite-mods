-- Both the resident service and programs loading a fresh API use the same
-- packet format, duplicate filter and DNS protocol. The resident driver can
-- address world radios in one operation. A Lua environment supplies its own ports.
local service,encodePacket=...
if type(service)~="function" then service=nil end
local expect=dofile("rom/modules/main/cc/expect.lua").expect
local rednet={CHANNEL_BROADCAST=65535,CHANNEL_REPEAT=65533,CHANNEL_REPEATER=65533,MAX_ID_CHANNELS=65500}
local function address(id) return id==65535 and id or id%rednet.MAX_ID_CHANNELS end
local function modem(side)
    if peripheral.getType(side)=="modem" then
        local function method(name)
            return function(...) return peripheral.call(side,name,...) end
        end
        return {open=method("open"),close=method("close"),isOpen=method("isOpen"),transmit=method("transmit")}
    end
end
local function both(side)
    local port=modem(side)
    if port and port.isOpen(os.getComputerID()%rednet.MAX_ID_CHANNELS) and port.isOpen(rednet.CHANNEL_BROADCAST) then return port end
end
function rednet.open(side)
    expect(1,side,"string")
    if service then service("open",side) return end
    local port=modem(side)
    if not port then error("No such modem: "..side,2) end
    port.open(os.getComputerID()%rednet.MAX_ID_CHANNELS)
    port.open(rednet.CHANNEL_BROADCAST)
end
function rednet.close(side)
    if side~=nil then expect(1,side,"string") end
    if service then
        if side then service("close",side) else service("close") end
        return
    end
    if side==nil then
        for _,name in ipairs(peripheral.getNames()) do if both(name) then rednet.close(name) end end
        return
    end
    local port=modem(side)
    if not port then error("No such modem: "..side,2) end
    port.close(os.getComputerID()%rednet.MAX_ID_CHANNELS)
    port.close(rednet.CHANNEL_BROADCAST)
end
function rednet.isOpen(side)
    if side~=nil then expect(1,side,"string") end
    if service then
        if side then return service("isOpen",side)=="true" end
        return service("isOpen")=="true"
    end
    if side then return both(side)~=nil end
    for _,name in ipairs(peripheral.getNames()) do if both(name) then return true end end
    return false
end
local hosted,received_messages={},{}
local prune_received_timer
local function fresh(packet)
    local id=packet.nMessageID
    if received_messages[id] then return false end
    received_messages[id]=os.clock()+9.5
    if not prune_received_timer then prune_received_timer=os.startTimer(10) end
    return true
end
function rednet.send(target,message,protocol)
    expect(1,target,"number")
    if protocol~=nil then expect(3,protocol,"string") end
    local packet={nSender=os.getComputerID(),nRecipient=target,nMessageID=math.random(1,2147483647),
                  message=message,sProtocol=protocol}
    fresh(packet)
    if target==packet.nSender then
        os.queueEvent("rednet_message",target,message,protocol)
        return true
    end
    if service then
        return service("send",math.floor(address(target)),encodePacket(packet))=="true"
    end
    local sent=false
    for _,name in ipairs(peripheral.getNames()) do
        local port=both(name)
        if port then
            local reply=packet.nSender%rednet.MAX_ID_CHANNELS
            port.transmit(address(target),reply,packet)
            port.transmit(rednet.CHANNEL_REPEAT,reply,packet)
            sent=true
        end
    end
    return sent
end
local function receivePacket(side,channel,reply,packet)
    local mine=os.getComputerID()
    if channel~=mine%rednet.MAX_ID_CHANNELS and channel~=rednet.CHANNEL_BROADCAST then return end
    if type(packet)~="table" or type(side)~="string" then return end
    local id,from=packet.nMessageID,packet.nSender
    if type(id)~="number" or id~=id or received_messages[id] then return end
    if from~=nil and (type(from)~="number" or from~=from) then return end
    if channel~=rednet.CHANNEL_BROADCAST and packet.nRecipient~=mine then return end
    if rednet.isOpen(side) and fresh(packet) then
        os.queueEvent("rednet_message",from or reply,packet.message,packet.sProtocol)
    end
end
local function deliver(event,sender,payload,protocol,packet)
    if event=="modem_message" then
        receivePacket(sender,payload,protocol,packet)
    elseif event=="rednet_message" and protocol=="dns" and type(payload)=="table" and payload.sType=="lookup" then
        local name=hosted[payload.sProtocol]
        if name and (payload.sHostname==nil or payload.sHostname==name) then
            pcall(rednet.send,sender,{sType="lookup response",sProtocol=payload.sProtocol,sHostname=name},"dns")
        end
    end
end
function rednet.broadcast(message,protocol)
    if protocol~=nil then expect(2,protocol,"string") end
    rednet.send(rednet.CHANNEL_BROADCAST,message,protocol)
end
function rednet.receive(protocol,timeout)
    if type(protocol)=="number" and timeout==nil then timeout,protocol=protocol,nil end
    if protocol~=nil then expect(1,protocol,"string") end
    if timeout~=nil then expect(2,timeout,"number") end
    local timer=timeout and os.startTimer(timeout)
    while true do
        local event,sender,msg,tag=os.pullEvent(not timer and "rednet_message" or nil)
        if timer and event=="timer" and timer==sender then return nil end
        if event=="rednet_message" and (not protocol or tag==protocol) then
            if timer then os.cancelTimer(timer) end
            return sender,msg,tag
        end
    end
end
function rednet.host(protocol,name)
    expect(1,protocol,"string") expect(2,name,"string")
    if name=="localhost" then error("Reserved hostname",2) end
    if hosted[protocol]==name then return end
    -- Check the same routes a client will use, including rednet repeaters.
    local existing=rednet.lookup(protocol,name)
    if existing~=nil then error("Hostname in use",2) end
    if service then service("host",protocol,name) end
    hosted[protocol]=name
end
function rednet.unhost(protocol)
    expect(1,protocol,"string")
    if service then service("unhost",protocol) end
    hosted[protocol]=nil
end
function rednet.lookup(protocol,name,timeout)
    expect(1,protocol,"string")
    if name~=nil then expect(2,name,"string") end
    if timeout~=nil then expect(3,timeout,"number") end
    local results={}
    if service and timeout==0 then
        -- An explicit zero gives a snapshot of directly reachable stations.
        results={service("lookup",protocol,name,name==nil)}
        for i=1,#results do results[i]=tonumber(results[i]) end
    elseif hosted[protocol] and (not name or name=="localhost" or name==hosted[protocol]) then
        results[1]=os.getComputerID()
    end
    if name and results[1] then return results[1] end
    if timeout==0 or not rednet.isOpen() then
        if name then return nil end
        return table.unpack(results)
    end
    local known={}
    for _,v in ipairs(results) do known[v]=true end
    rednet.broadcast({sType="lookup",sProtocol=protocol,sHostname=name},"dns")
    local timer=os.startTimer(timeout or 2)
    while true do
        local event,sender,msg,tag=os.pullEvent()
        if event=="timer" and sender==timer then
            if name then return nil end
            return table.unpack(results)
        end
        if event=="rednet_message" and tag=="dns" and type(msg)=="table" and msg.sType=="lookup response"
            and msg.sProtocol==protocol and (not name or msg.sHostname==name) and not known[sender] then
            if name then os.cancelTimer(timer) return sender end
            known[sender]=true results[#results+1]=sender
        end
    end
end
-- The resident driver sees both queued Lua events and hardware input. A
-- program loading a separate copy drives the same handler with rednet.run().
local function process(event,first,...)
    if event=="timer" and first==prune_received_timer then
        local now=os.clock()
        prune_received_timer=nil
        for id,untilTime in pairs(received_messages) do
            if untilTime<=now then received_messages[id]=nil end
        end
        if next(received_messages) then prune_received_timer=os.startTimer(10) end
    else
        deliver(event,first,...)
    end
end
local running=service~=nil
function rednet.run()
    if running then error("rednet is already running",2) end
    running=true
    while true do
        local event,first,a,b,c=os.pullEventRaw()
        if event~="timer" or first==prune_received_timer and next(received_messages) then
            process(event,first,a,b,c)
        end
    end
end
for name,operation in pairs(rednet) do _ENV[name]=operation end
return rednet,process
