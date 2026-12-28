-- Rooms use the same Radio or Link Port as ordinary rednet programs.
local function chatRoom(mode,room,nick)
    if (mode~="host" and mode~="join") or not room or room=="" or mode=="join" and not nick then
        print("chat host <room>")
        print("chat join <room> <nickname>")
        return
    end
    local opened
    if not rednet.isOpen() then
        local modem=assert(peripheral.find("modem"),"Attach a Radio or Link Port")
        opened=peripheral.getName(modem)
        rednet.open(opened)
    end
    local registered,server,token,timer
    local maxLine=2048
    local sizeWarning="* Please send at most "..maxLine.." bytes per line"
    local members={}
    local function send(dest,who,kind,text,name)
        rednet.send(dest,{nUserID=who,sType=kind,sText=text,sUsername=name},"chat")
    end
    local function host()
        rednet.host("chat",room)
        registered=true
        local count=0
        local function census()
            print(count..(count==1 and " user connected." or " users connected."))
        end
        local function tell(line,only)
            if only then send(only.id,only.token,"text",line) return end
            print(line)
            for _,user in pairs(members) do send(user.id,user.token,"text",line) end
        end
        local function available(s,owner)
            if type(s)~="string" or #s>32 or not s:match("^[%w_ -]+$") or s:match("^ ") or s:match(" $") then
                return false
            end
            for _,user in pairs(members) do
                if user~=owner and user.name:lower()==s:lower() then return false end
            end
            return true
        end
        local function leave(user,why)
            members[user.token]=nil
            count=count-1
            tell("* "..user.name..why)
            census()
        end
        local function chat(user,text)
            if type(text)~="string" then return end
            if #text>maxLine then tell(sizeWarning,user) return end
            text=text:gsub("%c"," ")
            local cmd,body=text:match("^/(%a+)%s*(.*)$")
            if not cmd then tell("<"..user.name.."> "..text)
            elseif cmd=="me" then
                if body=="" then tell("* Usage: /me <action>",user)
                else tell("* "..user.name.." "..body) end
            elseif cmd=="nick" then
                if body=="" then tell("* Usage: /nick <name>",user)
                elseif not available(body,user) then tell("* Choose another nickname",user)
                else
                    local was=user.name
                    user.name=body
                    tell("* "..was.." is now "..body)
                end
            elseif cmd=="users" then
                local active={}
                for _,u in pairs(members) do active[#active+1]=u.name end
                table.sort(active)
                tell("Online: "..table.concat(active,", "),user)
            elseif cmd=="logout" then leave(user," left")
            elseif cmd=="help" then tell("* /help  /users  /me words  /nick name  /logout",user)
            else tell("* Unknown command /"..cmd..". Try /help",user) end
        end
        print("Hosting",room)
        census()
        timer=os.startTimer(15)
        while true do
            local event,id,p,protocol=os.pullEvent()
            if event=="timer" and id==timer then
                for _,user in pairs(members) do
                    if user.pinging then leave(user," timed out")
                    else user.pinging=true send(user.id,user.token,"ping to client") end
                end
                timer=os.startTimer(15)
            elseif event=="rednet_message" and protocol=="chat" and type(p)=="table" and
                    type(p.nUserID)=="number" and p.nUserID%1==0 then
                local key=p.nUserID
                local user=members[key]
                if p.sType=="login" and not user then
                    if count>=64 then send(id,key,"kick","Room full")
                    elseif available(p.sUsername) then
                        members[key]={id=id,token=key,name=p.sUsername}
                        count=count+1
                        tell("* "..p.sUsername.." joined "..room)
                        census()
                    else send(id,key,"kick","Choose another nickname") end
                elseif user and user.id==id then
                    user.pinging=false
                    if p.sType=="chat" then chat(user,p.sText)
                    elseif p.sType=="ping to server" then send(id,key,"pong to client")
                    elseif p.sType=="logout" then leave(user," left") end
                end
            end
        end
    end
    local function join()
        server=assert(rednet.lookup("chat",room),"Room not found")
        token=math.random(1,2147483646)
        local screen=term.current()
        local ink,paper=screen.getTextColor(),screen.getBackgroundColor()
        local accent=screen.isColour() and colors.cyan or colors.white
        local width,height,body,entry
        local messages,history={},{}
        local function display(line,first)
            term.redirect(body)
            if not first then newline() end
            local author=line:match("^<[^>]*>")
            if author then
                term.setTextColor(accent)
                write(author)
                line=line:sub(#author+1)
            end
            term.setTextColor(line:sub(1,1)=="*" and accent or colors.white)
            write(line)
            term.redirect(entry)
            entry.restoreCursor()
        end
        local function add(line)
            if #messages==100 then table.remove(messages,1) end
            display(line,#messages==0)
            messages[#messages+1]=line
        end
        local function arrange()
            width,height=screen.getSize()
            local top=height>2 and 2 or 1
            local rows=math.max(1,height-top)
            screen.setBackgroundColor(colors.black)
            screen.clear()
            if top==2 then
                screen.setTextColor(accent)
                screen.setCursorPos(1,1)
                screen.write(("# "..room):sub(1,width))
            end
            if not body then
                body=window.create(screen,1,top,width,rows,false)
                entry=window.create(screen,1,height,width,1)
            else
                body.setVisible(false)
                body.reposition(1,top,width,rows)
                entry.reposition(1,height,width,1)
            end
            -- Reflow only the most recent messages. Keep the draft and its cursor.
            body.clear()
            body.setCursorPos(1,1)
            local start=math.max(1,#messages-rows+1)
            for i=start,#messages do display(messages[i],i==start) end
            body.setVisible(height>1)
            entry.restoreCursor()
        end
        -- Keep read() in its own row. Replies can arrive at any point during
        -- editing, including while the player is browsing the send history.
        local reader={thread=coroutine.create(function()
            while true do
                entry.setCursorPos(1,1)
                entry.setTextColor(accent)
                if width>2 then entry.write("> ") end
                entry.setTextColor(colors.white)
                local line=read(nil,history)
                if line=="/logout" or line:match("^/logout%s") then return end
                if #line>maxLine then
                    add(sizeWarning)
                elseif line~="" then
                    if line~=history[#history] then
                        history[#history+1]=line
                        if #history>100 then table.remove(history,1) end
                    end
                    send(server,token,"chat",line)
                end
            end
        end)}
        local function listen()
            arrange()
            term.redirect(entry)
            send(server,token,"login",nil,nick)
            timer=os.startTimer(15)
            local pinging=false
            if advanceProcess(reader,table.pack()) then return end
            while true do
                local args=table.pack(os.pullEvent())
                local event,id,p,protocol=unpack(args,1,args.n)
                if event=="timer" and id==timer then
                    if pinging then return "Room timed out" end
                    pinging=true
                    send(server,token,"ping to server")
                    timer=os.startTimer(15)
                elseif event=="rednet_message" and id==server and protocol=="chat" and type(p)=="table" and
                        p.nUserID==token then
                    pinging=false
                    if p.sType=="text" and type(p.sText)=="string" then
                        add(p.sText:sub(1,maxLine+256):gsub("%c"," "))
                    elseif p.sType=="ping to client" then send(server,token,"pong to server")
                    elseif p.sType=="kick" then return type(p.sText)=="string" and p.sText or "Room closed" end
                else
                    if event=="term_resize" then arrange() end
                    if event=="mouse_click" or event=="mouse_drag" then args[4]=args[4]-height+1 end
                    if advanceProcess(reader,args) then return end
                end
            end
        end
        local ok,notice=pcall(listen)
        -- Let read() release the computer's line input flag on a remote close.
        if entry and coroutine.status(reader.thread)=="suspended" then
            term.redirect(entry)
            pcall(advanceProcess,reader,table.pack("terminate"))
        end
        term.redirect(screen)
        screen.setCursorBlink(false)
        screen.setTextColor(ink)
        screen.setBackgroundColor(paper)
        screen.setCursorPos(1,select(2,screen.getSize()))
        screen.clearLine()
        if not ok then error(notice,0) end
        if notice then printError(notice) end
        print("Disconnected.")
    end
    local ok,why=pcall(mode=="host" and host or join)
    if timer then os.cancelTimer(timer) end
    if registered then
        pcall(rednet.unhost,"chat")
        for _,user in pairs(members) do pcall(send,user.id,user.token,"kick","Room closed") end
    end
    if server and token then pcall(send,server,token,"logout") end
    if opened then pcall(rednet.close,opened) end
    if not ok then error(why,0) end
end
