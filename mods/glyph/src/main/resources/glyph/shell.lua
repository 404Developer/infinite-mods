local enterShell,activeTask
local saveContext=dofile("rom/modules/main/cc/internal/error_hints.lua").handler
local function diagnose(err,path,source,syntax,scope)
    local ok=pcall(function()
        local api=require("cc.internal.exception")
        api.report(err,coroutine.running(),{[path]=source},syntax,scope)
    end)
    if not ok then printError(err) end
end
local function protectEnvironment(env)
    if settings.get("bios.strict_globals") then
        getmetatable(env).__newindex=function(_,key)
            error("Attempt to create global "..tostring(key),2)
        end
    end
end
local function executeNamed(s,source,name,...)
    local screen=term.current()
    local env=setmetatable({shell=shell,multishell=multishell,arg={[0]=name,...}},{__index=_G})
    env.require,env.package=makePackage(env,fs.getDir(source))
    local f,err=load(s,"@"..source,"t",env)
    if not f then diagnose(err,source,s,true) return false end
    protectEnvironment(env)
    local context={}
    local ok,result=xpcall(f,saveContext(context),...)
    term.redirect(screen)
    if not ok and result and result~="" then diagnose(result,source,s,false,context.scope) end
    return ok
end
local function execute(s,source,...)
    local old=running
    running=source
    local ok=executeNamed(s,source,source,...)
    running=old
    return ok
end
function os.run(env,path,...)
    local f,err=loadfile(path,"t",setmetatable(env,{__index=_G}))
    if not f then printError(err) return false end
    protectEnvironment(env)
    local ok,why=pcall(f,...)
    if not ok then printError(why) end
    return ok
end
local function count(value,default)
    local n=tonumber(value or default)
    assert(n and n>0 and n<=4096 and n==math.floor(n),"Expected a whole number from 1 to 4096")
    return n
end
local function travel(a,turn)
    local once=not turn and a[1]=="--once"
    local i=once and 2 or 1
    if not a[i] then
        print(turn and "Usage: turn <direction> <turns>" or "Usage: go <direction> <distance>")
        return true
    end
    local actions={}
    local function bind(action,aliases)
        for _,name in ipairs(names(aliases)) do actions[name]=action end
    end
    bind(turtle.turnLeft,"l lt left")
    bind(turtle.turnRight,"r rt right")
    if not turn then
        bind(turtle.forward,"f fd forward forwards")
        bind(turtle.back,"b bk back")
        bind(turtle.up,"u up")
        bind(turtle.down,"d dn down")
    end
    while i<=#a do
        local direction=tostring(a[i])
        local move=actions[direction:lower()]
        if not move then
            print("No such direction: "..direction)
            print(turn and "Try: left, right" or "Try: forward, back, up, down")
            return true
        end
        local steps=tonumber(a[i+1])
        i=i+(steps and 2 or 1)
        if steps==math.huge or steps==-math.huge then printError("Expected a finite distance") return false end
        local left=turn and math.floor(steps or 1) or math.ceil(steps or 1)
        while left>0 do
            local moved,why=move()
            if moved then
                left=left-1
            elseif not once and (why=="Out of fuel" or why=="Movement obstructed" and turtle.getFuelLevel()==0) then
                print("Out of fuel") return true
            elseif not once and why=="Movement obstructed" then
                -- Retry this step only. Sleeping also lets Stop break the wait.
                sleep(.5)
            else
                -- A claim or world boundary needs a new route.
                printError(why or "Movement failed") return false
            end
        end
    end
    return true
end
local function onDisplay(side,fn)
    local task={thread=coroutine.create(fn)}
    local releases={}
    if advanceProcess(task,table.pack()) then return end
    while true do
        local event=table.pack(os.pullEventRaw())
        local kind,source=event[1],event[2]
        -- Deliver the original event first. It can change the program's
        -- filter or finish it before a matching terminal event is due.
        if accepts(task.filter,kind) and advanceProcess(task,event) then return end
        local mapped
        if kind=="timer" then
            mapped=releases[source]
            if mapped then releases[source]=nil end
        elseif source==side then
            if kind=="monitor_resize" then
                mapped=table.pack("term_resize")
            elseif kind=="monitor_touch" and accepts(task.filter,"mouse_click") then
                -- Keep each tap's own coordinates even when releases overlap.
                releases[os.startTimer(.1)]=table.pack("mouse_up",1,event[3],event[4])
                mapped=table.pack("mouse_click",1,unpack(event,3,event.n))
            end
        end
        if mapped and accepts(task.filter,mapped[1]) and advanceProcess(task,mapped) then return end
    end
end
local function remember(history,line)
    if line~="" and history[#history]~=line then
        history[#history+1]=line
        if #history>100 then table.remove(history,1) end
    end
end
local function interactive()
    local pretty=systemModule("cc.pretty")
    local exception=systemModule("cc.internal.exception")
    local history,sources={},{}
    local index,finished=1,false
    local env=setmetatable({}, {__index=_G})
    env.exit=setmetatable({},{
        __call=function() finished=true end,
        __tostring=function() return "Call exit() to exit." end
    })
    env._echo=function(...) return ... end
    env.require,env.package=makePackage(env,dir)
    local function complete(line)
        local word=line:match("[%w_.:]+$")
        if word then return textutils.complete(word,env) end
    end
    local function evaluate(line)
        -- A function can fail many prompts after its definition. Retain the
        -- original lines for this session, including the first line of each call.
        local name="=lua["..index.."]"
        local fn,err
        if load("return "..line,name,"t",env) then
            -- Keep the calling frame for diagnostics, preserving nil results.
            fn,err=load("return _echo("..line.."\n)",name,"t",env)
        else
            fn,err=load(line,name,"t",env)
        end
        if not fn then
            diagnose(err,name:sub(2),line,true)
            return
        end
        sources[name]=line
        index=index+1
        local context={}
        local results=table.pack(exception.try_scoped(context,fn))
        if not results[1] then
            exception.report(results[2],results[3],sources,false,context.scope)
            return
        end
        for i=2,results.n do
            local value=results[i]
            local printed=pcall(pretty.pretty_print,value,{
                function_args=settings.get("lua.function_args"),
                function_source=settings.get("lua.function_source")
            })
            if not printed then print(tostring(value)) end
        end
    end
    if term.isColour() then term.setTextColour(colours.yellow) end
    print("Glyph  /  Interactive Lua prompt")
    print(tostring(env.exit))
    term.setTextColour(colours.white)
    while not finished do
        write("lua> ")
        local line=read(nil,history,settings.get("lua.autocomplete") and complete or nil)
        if line:find("%S") and history[#history]~=line then history[#history+1]=line end
        if line:match("^%s*local%s") and settings.get("lua.warn_against_use_of_local") then
            if term.isColour() then term.setTextColour(colours.yellow) end
            print("Local variables last for this line only.")
            term.setTextColour(colours.white)
        end
        evaluate(line)
    end
end
local function connect(url,host,send)
    local allowed,why=http.checkURL(url)
    if not allowed then printError(why) return end
    write("Connecting to "..(host or url).."... ")
    local handle,err,failed=send()
    if not handle then
        print("Failed.")
        if failed then failed.close() end
        printError(err)
        return
    end
    print("Success.")
    return handle
end
local function download(url,name,run,args,first,host)
    local destination
    if not run then
        name=name or (url:match("^[^?#]+") or ""):match("([^/]+)$")
        assert(name and #name>0,"Choose a destination file")
        destination=shell.resolve(name)
        assert(not fs.exists(destination),"File already exists")
    end
    local response=connect(url,host,function() return http.get(url,nil,true) end)
    if not response then return false end
    local contents=response.readAll() or ""
    local headers=response.getResponseHeaders and response.getResponseHeaders() or {}
    response.close()
    if host and headers["Content-Type"] and headers["Content-Type"]:lower():find("text/html",1,true) then
        printError("Expected a text paste") return false
    end
    if run then return execute(contents,"web.lua",unpack(args,first)) end
    local ok,err=pcall(file,"create",destination,contents)
    if not ok then printError("Cannot save file: "..err) return true end
    print("Saved",destination)
    return true
end
local function paste(args)
    local root=settings.get("pastebin.url"):gsub("/+$","")
    local public=root=="" or root=="https://pastebin.com"
    local host=public and "pastebin.com" or root
    local mode=args[1]
    if not args[2] or (mode~="put" and mode~="get" and mode~="run") then
        print("Usages:\npastebin put <filename>\npastebin get <code> <filename>\npastebin run <code> <arguments>")
        return true
    end
    if mode=="put" then
        local path=shell.resolve(args[2])
        if not fs.exists(path) or fs.isDir(path) then print("No such file") return true end
        local f=assert(fs.open(path,"rb"))
        local bytes=f.readAll() or "" f.close()
        local url=public and "https://pastebin.com/api/api_post.php" or root
        local response=connect(url,host,function()
            if public then return http.post({url=url,body=bytes,pastebin=true,redirect=false}) end
            return http.post(url,bytes,{["Content-Type"]="text/plain"})
        end)
        if not response then return false end
        local result=response.readAll() or ""
        response.close()
        if not public then print(result) return true end
        local code=result:match("^https://pastebin%.com/([%w_%-]+)%s*$")
        if not code then printError("Paste service rejected the upload") return false end
        print("Uploaded as https://pastebin.com/"..code)
        print('Run "pastebin get '..code..'" to download anywhere')
        return true
    end
    local key=args[2]
    if public then key=key:match("^https?://pastebin%.com/raw/([%w_%-]+)$") or key:match("^https?://pastebin%.com/([%w_%-]+)$") or key end
    assert(key:match("^[%w_%-]+$"),"Invalid paste ID")
    return download((public and "https://pastebin.com/raw/" or root.."/")..key,args[3] or key,mode=="run",args,3,host)
end
-- A handbook keeps its ink and paper aligned with each byte through wrapping.
-- Topics from a user's help path work just like the pages in the built-in ROM.
local function handbook(topic,prefix)
    local text,markdown
    topic=topic or "intro"
    if topic=="index" then
        local entries={}
        for _,name in ipairs(help.topics()) do
            if not prefix or name:sub(1,#prefix)==prefix then entries[#entries+1]=name end
        end
        text=#entries>0 and "Help topics available:\n"..table.concat(entries,"  ") or "No matching topics"
    else
        local path=help.lookup(topic)
        if not path then printError("No help available") return end
        local f=assert(fs.open(path,"r"))
        text=f.readAll():gsub("\r\n","\n"):gsub("\n$","")
        f.close()
        markdown=path:sub(-3)==".md"
        if turtle and path=="rom/help/intro.txt" then
            text=text.."\nTry refuel 1, go forward 2, turn right"
        end
    end
    local strings=require("cc.strings")
    local function style(raw)
        local title=markdown and raw:match("^#+ +(.+)")
        if title then return raw,("4"):rep(#raw),("f"):rep(#raw),title end
        if not markdown then return raw end
        raw=raw:gsub("^( *)[.*]( +)","%1\7%2")
        local parts,background={},{}
        local at=1
        for first,code,after in raw:gmatch("()`([^`]+)`()") do
            parts[#parts+1]=raw:sub(at,first-1)
            parts[#parts+1]=code
            background[#background+1]=("f"):rep(first-at)..("7"):rep(#code)
            at=after
        end
        if at==1 then return raw end
        parts[#parts+1]=raw:sub(at)
        background[#background+1]=("f"):rep(#raw-at+1)
        return table.concat(parts),nil,table.concat(background)
    end
    local width,height,rows,lines,sections
    local function layout()
        width,height=term.getSize()
        rows=math.max(1,height-1)
        lines,sections={},{}
        for _,raw in ipairs(strings.split(text,"\n",true)) do
            local plain,ink,paper,title=style(raw)
            if title then sections[#sections+1]={row=#lines+1,title=title} end
            local at=1
            for _,line in ipairs(strings.wrap(plain,width)) do
                -- Wrapping can consume a space between two words.
                local first=plain:find(line,at,true) or at
                at=first+#line
                lines[#lines+1]={line,ink and ink:sub(first,at-1),paper and paper:sub(first,at-1)}
            end
        end
    end
    layout()
    local white,black
    local function draw(line,y)
        term.setCursorPos(1,y)
        local value,ink,paper=unpack(line,1,3)
        if not white or #white~=width then white,black=("0"):rep(width),("f"):rep(width) end
        term.blit(value..(" "):rep(width-#value),ink and ink..white:sub(#ink+1) or white,
            paper and paper..black:sub(#paper+1) or black)
    end
    if #lines<=rows then
        for _,line in ipairs(lines) do
            draw(line,select(2,term.getCursorPos()))
            newline()
        end
        return
    end
    local first,section=1,0
    local prior,blink=term.getTextColor(),term.getCursorBlink()
    local function redraw()
        while section>0 and sections[section].row>first do section=section-1 end
        while sections[section+1] and sections[section+1].row<=first do section=section+1 end
        for y=1,rows do draw(lines[first+y-1] or {""},y) end
        if height==1 then return end
        local title="Help: "..topic
        if section>0 then title=title.." ("..sections[section].title..")" end
        local counter=math.ceil(first/rows).."/"..math.ceil(#lines/rows)
        local hint=counter.."  < Back  Next >  Q"
        if #title+#hint>=width then hint=counter.." Q" end
        if #title+#hint>=width then hint="" end
        term.setCursorPos(1,height)
        term.setTextColor(colors.yellow)
        term.write(strings.ensure_width(title,width-#hint)..hint)
    end
    local function browse()
        term.setCursorBlink(false)
        term.clear()
        redraw()
        while true do
            local event,key,x=os.pullEventRaw()
            local button=event=="key" and key
            local click=event=="mouse_click"
            local last=math.max(1,#lines-rows+1)
            local nextRow=first
            if event=="terminate" or button==keys.escape then return end
            if button==keys.q then
                require("cc.internal.event").discard_char()
                return
            end
            if event=="term_resize" then
                layout()
                section=0
                first=math.max(1,math.min(first,#lines-rows+1))
                redraw()
            elseif button==keys.home then nextRow=1
            elseif button==keys["end"] then nextRow=last
            elseif button==keys.up or event=="mouse_scroll" and key<0 then
                nextRow=math.max(1,first-1)
            elseif button==keys.down or event=="mouse_scroll" and key>0 then
                if first<last then nextRow=first+1 end
            elseif button==keys.pageUp then nextRow=math.max(1,first-math.max(1,rows-1))
            elseif button==keys.pageDown then
                if first<last then nextRow=math.min(last,first+math.max(1,rows-1)) end
            elseif button==keys.left and section>1 then nextRow=sections[section-1].row
            elseif button==keys.right and sections[section+1] then nextRow=sections[section+1].row
            elseif button==keys.left or click and x<=width/2 then nextRow=math.max(1,first-rows)
            elseif button==keys.right or button==keys.enter or button==keys.space or event=="line" or click then
                if first>=last then return end
                nextRow=first+rows
            end
            if event~="term_resize" and nextRow~=first then first=nextRow redraw() end
        end
    end
    local ok,reason=pcall(browse)
    term.setTextColor(prior)
    term.setCursorBlink(blink)
    term.setCursorPos(1,1)
    term.clear()
    if not ok then error(reason,0) end
end

-- The welcome message runs on the boot path. Open each source once, without
-- resolving another shell command or probing the path before the open.
local function welcome()
    local date=os.date("*t")
    local holiday=({[101]="Happy new year!",[428]="Ed Balls",[1031]="OOoooOOOoooo! Spooky!",
        [1224]="Merry X-mas!",[1225]="Merry X-mas!"})[100*date.month+date.day]
    if holiday then print(holiday) return end
    local messages={}
    for path in settings.get("motd.path"):gmatch("[^:]+") do
        local source=fs.open(path,"r")
        if source then
            while true do
                local line=source.readLine()
                if not line then break end
                messages[#messages+1]=line
            end
            source.close()
        end
    end
    print(#messages>0 and messages[math.random(1,#messages)] or "missingno")
end

local command
local function dispatch(shell,program,invoked,a,line,depth,chain,fromPrompt)
    -- Only a resolved ROM entry can run a built-in. Local tools can use the same names.
    local cmd=program and program:match("^rom/programs/") and fs.getName(program):gsub("%.lua$","")
    local p=(cmd=="list" or cmd=="cd" or cmd=="mkdir" or cmd=="edit" or cmd=="drive")
        and shell.resolve(a[1] or "")
    if cmd=="clear" then
        local mode=a[1] or "screen"
        if mode=="screen" or mode=="all" then
            term.clear()
            term.setCursorPos(1,1)
        end
        if mode=="palette" or mode=="all" then
            for bit=0,15 do
                local ink=2^bit
                term.setPaletteColour(ink,term.nativePaletteColour(ink))
            end
        elseif mode~="screen" then
            print("Usages:")
            print(invoked)
            for _,option in ipairs({"screen","palette","all"}) do print(invoked.." "..option) end
        end
    elseif cmd=="exit" then shell.exit()
    elseif cmd=="shell" then
        local oldDir,oldPath,oldAliases,oldExit=dir,path,aliases,activeTask.exit
        dir,path,aliases,activeTask.exit=shell.dir(),shell.path(),shell.aliases(),false
        local ok,result
        if #a>0 then ok,result=pcall(command,table.concat(a," "),nil,depth+1)
        else ok,result=pcall(enterShell,false) end
        dir,path,aliases,activeTask.exit=oldDir,oldPath,oldAliases,oldExit
        if not ok then error(result,0) end
        -- The child shell can exit normally even if its last command failed.
        return true
    elseif cmd=="bg" or cmd=="fg" then
        if not shell.openTab then printError("Requires multishell") return true end
        local tab
        if #a==0 then tab=shell.openTab("shell") else tab=shell.openTab(unpack(a)) end
        if cmd=="fg" and tab then shell.switchTab(tab) end
    elseif multishell and cmd=="tabs" then
        for i=1,multishell.getCount() do print(i,multishell.getTitle(i)) end
    elseif multishell and cmd=="tab" then assert(multishell.setFocus(tonumber(a[1])),"No such tab")
    elseif cmd=="about" then
        term.setTextColour(colors.yellow)
        print(os.version().." on ".._HOST)
        term.setTextColour(colors.white)
        print("Infinite Glyph "..os.glyphVersion())
        print(_VERSION)
    elseif cmd=="hello" then
        if term.isColour() then term.setTextColour(2^math.random(0,15)) end
        textutils.slowPrint(a[1] and "Hello, "..a[1].."!" or "Hello World!")
        term.setTextColour(colors.white)
    elseif cmd=="motd" then welcome()
    elseif cmd=="apis" then
        local available,seen={},{}
        local function include(key)
            if not seen[key] then available[#available+1]=key seen[key]=true end
        end
        for key,value in pairs(_G) do
            if type(key)=="string" and type(value)=="table" and key~="_G" then include(key) end
        end
        include("shell")
        include("package")
        if multishell then include("multishell") end
        table.sort(available)
        textutils.pagedTabulate(available)
    elseif cmd=="set" then
        local key=a[1]
        local function display(value) return textutils.serialize(value,{compact=true}) end
        if not key then
            local entries={}
            for _,k in ipairs(settings.getNames()) do
                entries[#entries+1]=display(k).." is "..textutils.serialize(settings.get(k))
            end
            local _,row=term.getCursorPos()
            textutils.pagedPrint(table.concat(entries,"\n"),row-3)
        elseif not a[2] then
            local d=settings.getDetails(key)
            local pretty=require("cc.pretty")
            local status=pretty.text(key,colors.cyan).." is "..pretty.pretty(d.value)
            if d.default~=nil and d.default~=d.value then
                status=status.." (default is "..pretty.pretty(d.default)..")"
            end
            pretty.print(status)
            if d.description then print(d.description) end
        else
            -- The shell has already grouped quoted words. Only the first
            -- value is used, and table syntax is ordinary text here.
            local raw,option=a[2],settings.getDetails(key)
            local v=tonumber(raw) or raw
            if raw=="true" then v=true
            elseif raw=="false" then v=false
            elseif raw=="nil" then v=nil end
            if v==nil then
                settings.unset(key)
                print(display(key).." unset")
            elseif option.type and type(v)~=option.type then
                printError(display(raw).." is not a valid "..option.type..".")
            else
                settings.set(key,v)
                print(display(key).." set to "..display(v))
            end
            if v~=option.value and not settings.save() then printError("Cannot save settings") end
        end
    elseif cmd=="id" then
        local side=a[1]
        if not side then
            print("This is computer #"..os.getComputerID())
            local name=os.getComputerLabel()
            if name then print('This computer is labelled "'..name..'"') end
        elseif disk.hasAudio(side) then
            local title=disk.getAudioTitle(side)
            print(title and 'Has audio track "'..title..'"' or "Has untitled audio")
        elseif disk.hasData(side) then
            local number,name=disk.getID(side),disk.getLabel(side)
            print(number and "The disk is #"..number or "Non-disk data source")
            if name then print('Labelled "'..name..'"') end
        else print("No disk in drive "..side) end
    elseif cmd=="label" then
        local action=a[1]
        local required=action=="set" and 2 or 1
        if (action~="set" and action~="get" and action~="clear") or #a<required or #a>required+1 then
            print("Usages:")
            for _,usage in ipairs({"get","get <drive>","set <text>","set <drive> <text>","clear","clear <drive>"}) do
                print(invoked.." "..usage)
            end
            return true
        end
        -- A misspelled drive must never fall back to naming the computer.
        local side=#a>required and a[2] or nil
        if side and peripheral.getType(side)~="drive" then
            print("No disk drive named "..side)
        elseif side and not disk.hasData(side) then
            print("No disk in "..side.." drive")
        else
            local target=side and "Disk label" or "Computer label"
            if action~="get" then
                local value=action=="set" and a[#a] or nil
                if side then disk.setLabel(side,value) else os.setComputerLabel(value) end
            end
            local name
            if side then name=disk.getLabel(side) else name=os.getComputerLabel() end
            if name then
                local verb=action=="get" and " is " or " set to "
                print(target..verb..'"'..name..'"')
            elseif action=="get" then print("No "..target)
            else print(target.." cleared") end
        end
    elseif cmd=="programs" then textutils.pagedTabulate(shell.programs(a[1]=="all"))
    elseif cmd=="alias" then
        if a[3] then print("Usage: alias <alias> <program>")
        elseif a[2] then shell.setAlias(a[1],a[2])
        elseif a[1] then shell.clearAlias(a[1])
        else
            local entries={}
            for k,v in pairs(shell.aliases()) do entries[#entries+1]=k..":"..v end
            table.sort(entries)
            textutils.pagedTabulate(entries)
        end
    elseif cmd=="time" then print("The time is "..textutils.formatTime(os.time()).." on Day "..os.day())
    elseif cmd=="drive" then
        local drive=fs.getDrive(p)
        if not drive then print("No such path")
        else
            local free=fs.getFreeSpace(p)
            local size=type(free)~="number" and tostring(free)
                or free>=1000000 and math.floor(free/100000)/10 .."MB"
                or free>=1000 and math.floor(free/100)/10 .."KB"
                or free.."B"
            print(drive.." ("..size.." remaining)")
        end
    elseif cmd=="eject" then
        if not a[1] then print("Usage: eject <drive>")
        elseif disk.isPresent(a[1]) then disk.eject(a[1])
        else print("Nothing in "..a[1].." drive") end
    elseif (cmd=="wget" or cmd=="pastebin") and not http then
        printError(cmd.." needs the HTTP API. This server has disabled it.")
    elseif cmd=="wget" then
        local run=a[1]=="run"
        local url=a[run and 2 or 1]
        if not url then print("Usage:\nwget <url> [filename]\nwget run <url>") return true end
        return download(url,a[2],run,a,3)
    elseif cmd=="pastebin" then return paste(a)
    elseif cmd=="chat" then chatRoom(a[1],a[2],a[3])
    elseif cmd=="import" then
        print("Choose Transfer above the editor. Press Q to cancel.")
        local files
        while not files do
            local event,item=os.pullEvent()
            if event=="key" and item==keys.q then return true end
            if event=="file_transfer" then files=item.getFiles and item.getFiles() or item end
        end
        if #files==0 then printError("No files to transfer") return true end
        local ok,err=require("cc.internal.import")(files,function(path,bytes,overwrite)
            file(overwrite and "save" or "create",path,bytes)
            print("Imported",path)
        end)
        if not ok then if err then printError(err) end return false end
    elseif cmd=="dj" then
        if a[1]=="stop" and not a[3] then disk.stopAudio(a[2])
        elseif not a[1] or a[1]=="play" and not a[3] then
            local name=a[2]
            if not name then
                local choices={}
                for _,side in ipairs(peripheral.getNames()) do
                    if disk.hasAudio(side) then choices[#choices+1]=side end
                end
                if #choices>0 then name=choices[math.random(1,#choices)] end
            end
            if not name then print("No Music Discs in attached disk drives")
            elseif disk.hasAudio(name) then
                print("Playing "..(disk.getAudioTitle(name) or "untitled audio"))
                disk.playAudio(name)
            else print("No Music Disc in disk drive: "..name) end
        else
            print("Usages:")
            print(invoked.." play")
            print(invoked.." play <drive>")
            print(invoked.." stop")
        end
    elseif cmd=="speaker" then
        local function chime(name)
            local device
            if name then device=peripheral.wrap(name) else device=peripheral.find("speaker") end
            assert(device and peripheral.hasType(device,"speaker"),"Attach a Chime"..(name and " at "..name or ""))
            return device
        end
        if a[1]=="stop" then
            if a[2] then chime(a[2]).stop()
            else
                local speakers={peripheral.find("speaker")}
                assert(#speakers>0,"Attach a Chime")
                for _,device in ipairs(speakers) do device.stop() end
            end
        elseif a[1]=="sound" then
            if not a[2] then error("Usage: "..invoked.." sound <sound> [volume] [pitch] [speaker]",0) end
            local function parameter(text,label,limit)
                if not text then return 1 end
                local n=tonumber(text)
                if not n then error(label.." must be a number",0) end
                if not (n>=0 and n<=limit) then error(label.." must be between 0 and "..limit,0) end
                return n
            end
            local volume=parameter(a[3],"Volume",3)
            local pitch=parameter(a[4],"Pitch",2)
            local speaker=chime(a[5])
            if not speaker.playSound(a[2],volume,pitch) then
                error(("Could not play sound %q"):format(a[2]),0)
            end
            print(("Played sound %q on speaker %q with volume %s and pitch %s."):format(
                a[2],peripheral.getName(speaker),tostring(volume),tostring(pitch)))
        elseif a[1]=="play" then
            local source=a[2]
            if not source then error("Usage: "..invoked.." play <file or url> [speaker]",0) end
            local speaker=chime(a[3])
            local path=source
            local f,reason,failed
            if source:match("^https?://") then
                if not http then error("The HTTP API is disabled on this server.",0) end
                print("Downloading...")
                f,reason,failed=http.get(source,nil,true)
                if failed then failed.close() end
                path=source:match("^[^?#]+") or source
            else
                path=shell.resolve(source)
                f,reason=fs.open(path,"rb")
            end
            if not f then
                printError("Could not play audio:")
                error(reason,0)
            end
            local started=false
            local ok,why=pcall(function()
                local chunks,unsupported=require("glyph.audio").reader(f,path)
                if not chunks then
                    printError("This Chime cannot play "..unsupported.." files.")
                    print("Run 'help speaker' to see supported formats.")
                    return
                end
                print("Playing "..path)
                local name=peripheral.getName(speaker)
                for samples in chunks do
                    while not speaker.playAudio(samples) do
                        repeat local _,port=os.pullEvent("speaker_audio_empty") until port==name
                    end
                    started=true
                end
            end)
            pcall(f.close)
            if not ok then
                if started then pcall(speaker.stop) end
                error(why,0)
            end
        else
            print("Usage:")
            print(invoked.." play <file or url> [speaker]")
            print(invoked.." sound <sound> [volume] [pitch] [speaker]")
            print(invoked.." stop [speaker]")
        end
    -- The gps and repeat programs run directly from the ROM.
    elseif cmd=="monitor" then
        local scaling=a[1]=="scale"
        local side=scaling and a[2] or a[1]
        if not a[2] or scaling and not a[3] then
            print("Usage:")
            print("  "..invoked.." <name> <program> <arguments>")
            print("  "..invoked.." scale <name> <scale>")
        elseif peripheral.getType(side)~="monitor" then print("No monitor named "..side)
        elseif scaling then
            local scale=tonumber(a[3])
            if not scale or scale<.5 or scale>5 then print("Invalid scale: "..a[3])
            else peripheral.call(side,"setTextScale",scale) end
        elseif not shell.resolveProgram(a[2]) then
            print("No such program: "..a[2])
        else
            print("Running "..a[2].." on monitor "..side)
            local old=term.redirect(peripheral.wrap(side))
            local ok,err=pcall(onDisplay,side,function() shell.execute(unpack(a,2)) end)
            term.redirect(old)
            if not ok then printError(err) end
        end
    elseif turtle and cmd=="excavate" then
        local side=tonumber(a[1])
        if a[3] or not side or side%1~=0 then print("Usage: "..invoked.." <diameter> [depth|below]")
        elseif side<1 then print("Excavate diameter must be positive")
        else
            local depth=a[2]=="below" and 4096 or a[2] and count(a[2])
            return excavate(side,depth)
        end
    elseif turtle and cmd=="dance" then return dance(a[1] and count(a[1]))
    elseif turtle and (cmd=="go" or cmd=="turn") then return travel(a,cmd=="turn")
    elseif turtle and cmd=="tunnel" then
        local length=tonumber(a[1])
        if a[3] or not length or length%1~=0 or a[2] and a[2]~="return" and a[2]~="narrow" then
            print("Usage: "..invoked.." <length> [return|narrow]")
        elseif length<1 then print("Tunnel length must be positive")
        else return tunnel(length,a[2]) end
    elseif cmd=="list" then
        if not fs.isDir(p) then printError("Not a directory")
        else
            local folders,files={},{}
            local hidden=settings.get("list.show_hidden")
            for _,name in ipairs(fs.list(p)) do
                if hidden or name:sub(1,1)~="." then
                    local group=fs.isDir(fs.combine(p,name)) and folders or files
                    group[#group+1]=name
                end
            end
            table.sort(folders)
            table.sort(files)
            textutils.pagedTabulate(term.isColor() and colors.green or colors.lightGray,folders,colors.white,files)
        end
    elseif cmd=="cd" then
        if not a[1] then print("Usage: cd <path>")
        elseif not fs.isDir(p) then print("Not a directory")
        else shell.setDir(p) end
    elseif cmd=="mkdir" then
        if not a[1] then print("Usage: mkdir <paths>") end
        for _,path in ipairs(a) do
            local ok,reason=pcall(fs.makeDir,shell.resolve(path))
            if not ok then printError(reason) end
        end
    elseif cmd=="edit" and not a[1] then print("Usage: edit <path>")
    elseif cmd=="cat" and fromPrompt and (a[1]==">" or a[1]==">>") then
        assert(a[2] and not a[3],"Use cat > <file> or cat >> <file>")
        p=shell.resolve(a[2])
        assert(not fs.isDir(p),"Choose a file, not a directory")
        assert(rpc("document",p,a[1])=="true","Open your placed Terminal and try again.")
    elseif cmd=="edit" and a[1]=="--page" and fromPrompt then
        a[1]=a[2]
        p=shell.resolve(a[1] or "")
        assert(a[1] and not fs.isDir(p),"Use edit <file>")
        local suffix=settings.get("edit.default_extension")
        if type(suffix)=="string" and suffix~="" and not p:find(".",1,true) and not fs.exists(p) then
            p=p.."."..suffix
        end
        rpc("editor",p)
    elseif cmd=="edit" and fromPrompt and (#a==1 or a[1]=="--classic") then
        local classic=a[1]=="--classic"
        if classic then table.remove(a,1) end
        assert(a[1],"Use edit <file>")
        p=shell.resolve(a[1])
        local suffix=settings.get("edit.default_extension")
        if type(suffix)=="string" and suffix~="" and not p:find(".",1,true) and not fs.exists(p) then
            p=p.."."..suffix
        end
        if classic or fs.isDir(p) or fs.isReadOnly(p) or rpc("document",p,"edit")~="true" then
            local f=assert(fs.open(program,"r"))
            local s=f.readAll() f.close()
            return executeNamed(s,program,invoked,unpack(a))
        end
    elseif cmd=="shutdown" or cmd=="reboot" then
        if term.isColour() then term.setTextColour(colors.yellow) end
        print("Goodbye")
        term.setTextColour(colors.white)
        sleep(1)
        if cmd=="shutdown" then os.shutdown() else os.reboot() end
    elseif cmd=="peripherals" then
        local found=peripheral.getNames()
        print("Attached Peripherals:")
        if #found==0 then print("None") end
        for _,side in ipairs(found) do
            print(side.." ("..table.concat({peripheral.getType(side)},", ")..")")
        end
    elseif cmd=="help" then handbook(a[1],a[2])
    elseif cmd=="lua" then
        if #a==0 then interactive()
        else
            -- Keep Glyph's one-line commands. A filename belongs at the shell.
            local body=line:match("^%s*%S+%s*(.*)$")
            if load(body,"=prompt","t",{}) then return execute(body,"prompt") end
            print("Start the interactive Lua prompt with lua.")
            print("To run a saved program, type its name at the shell.")
        end
    else
        local f,why=fs.open(program,"r")
        if not f then printError(why) return false end
        local s=f.readAll() f.close()
        if s:sub(1,2)=="#!" then
            chain=chain or {}
            local step=#chain+1
            chain[step],chain[program]=program,step
            if step==100 then
                printError("Hashbang recursion depth limit reached when loading file: "..program)
                return false
            end
            local args=words(s:match("^#!([^\r\n]*)"))
            local name=table.remove(args,1)
            local reader=name and shell.resolveProgram(name)
            -- A repeated script would read the same files until the 100th
            -- directive. Report that exact file without waiting on the drive.
            local loop=reader and chain[reader]
            if loop then
                local last=chain[loop+(100-loop)%(step-loop+1)]
                printError("Hashbang recursion depth limit reached when loading file: "..last)
                return false
            end
            if not reader then printError("Hashbang program not found: "..(name or "")) return false end
            if reader=="rom/programs/shell.lua" and #args==0 then
                printError("Cannot use the shell as a hashbang program") return false
            end
            args[#args+1]="/"..program
            for _,v in ipairs(a) do args[#args+1]=v end
            -- The interpreter owns arg[0] and its module search directory.
            -- The original script keeps its identity in the tab and shell API.
            return dispatch(shell,reader,name,args,name.." "..table.concat(args," "),depth,chain)
        end
        return executeNamed(s,program,invoked,unpack(a))
    end
    return true
end
-- Keep the launch frame alive during event waits, including nested shells.
-- A script interpreter belongs to the same frame as its input script.
command=function(line,arguments,depth,caller,fromPrompt)
    local sh=caller or shell
    local args=arguments or words(line)
    local invoked=table.remove(args,1)
    if not invoked then return false end
    local program=sh.resolveProgram(invoked)
    if not program then
        local ok,tip=pcall(function()
            local choices=sh.programs()
            for alias in pairs(sh.aliases()) do choices[#choices+1]=alias end
            return require("cc.internal.error_hints").closest(invoked,choices)
        end)
        printError("No such program"..(ok and tip and ". Did you mean "..tip.."?" or ""))
        return false
    end
    depth=depth or 0
    if depth>=100 then printError("Too many nested shells") return false end
    local parent,desktop=running,multishell
    local tab=desktop and desktop.getCurrent()
    local title=tab and desktop.getTitle(tab)
    running=program
    if tab then desktop.setTitle(tab,(fs.getName(program):gsub("%.lua$",""))) end
    local ok,result=pcall(dispatch,sh,program,invoked,args,line,depth,nil,fromPrompt)
    running=parent
    if title then desktop.setTitle(desktop.getCurrent(),title) end
    if not ok then error(result,0) end
    return result
end
local function shellLine(...)
    for i=1,select("#",...) do
        local kind=type(select(i,...))
        if kind~="string" and kind~="number" then
            error("bad argument #"..i.." (string or number expected, got "..kind..")",3)
        end
    end
    return table.concat({...}," ")
end
function shell.run(...) return command(shellLine(...)) end
function shell.runBuiltin(caller,program,...)
    checkShell(1,caller,"table")
    checkShell(2,program,"string")
    if not program:match("^/rom/programs/") then error("Expected a ROM program",2) end
    return command(shellLine(program,...),{program,...},0,caller)
end
function shell.execute(program,...)
    checkShell(1,program,"string")
    for i=1,select("#",...) do checkShell(i+1,select(i,...),"string") end
    local args={program,...}
    return command(shellLine(program,...),args)
end
_G._HOST="Infinite Glyph "..os.glyphVersion()
function shell.exit() activeTask.exit=true end
local function startups(root)
    local folder=fs.combine(root,"startup")
    local primary=shell.resolveProgram("/"..folder)
    if not fs.isDir(folder) then return primary and {primary} end
    -- An empty startup directory still selects this volume for the entire boot.
    local files={primary}
    for _,name in ipairs(fs.list(folder)) do
        local file=fs.combine(folder,name)
        if not fs.isDir(file) then files[#files+1]=file end
    end
    return files
end
local function startup()
    if settings.get("motd.enable") then welcome() end
    local files=settings.get("shell.allow_startup") and startups("")
    if settings.get("shell.allow_disk_startup") then
        -- Docks keep their mount names through ejects and cable changes. Name
        -- order in the root directory need not match peripheral discovery order.
        for _,dock in ipairs({peripheral.find("drive")}) do
            local ok,root=pcall(dock.getMountPath)
            if ok and type(root)=="string" and root:match("^disk%d*$") and fs.getDrive(root)==root then
                local external=startups(root)
                if external then files=external break end
            end
        end
    end
    if files then
        for _,file in ipairs(files) do shell.execute("/"..file) end
    end
end
local function transferAtPrompt(batch)
    local ok,why=systemModule("cc.internal.import")(batch,function(path,bytes,overwrite)
        file(overwrite and "save" or "create",path,bytes)
        print("Transferring "..path)
    end)
    if not ok and why then printError(why) end
    write(dir.."> ")
end
enterShell=function(boot)
local previous=activeTask.exit
local history={}
activeTask.exit=false
term.setTextColor(colors.lime)
if boot then print("GLYPH  /  "..kind:gsub("_"," ").."  #"..id)
else print(os.version()) end
term.setTextColor(colors.white)
if boot then
    print("Type help for commands.")
    local ok,why=pcall(startup)
    if not ok then printError(why) end
end
while not activeTask.exit do
    activeTask.ready=true
    write(dir.."> ")
    activeTask.promptText,activeTask.promptEdit="",false
    local ok,source,file=pcall(inputLine,nil,history,settings.get("shell.autocomplete") and shell.complete or nil,nil,transferAtPrompt,activeTask)
    activeTask.ready=false
    if not ok then printError(source)
    elseif file then execute(source,file)
    else
        remember(history,source)
        local ran,why=pcall(command,source,nil,nil,nil,true)
        if not ran then printError(why) end
    end
end
activeTask.exit=previous
end
