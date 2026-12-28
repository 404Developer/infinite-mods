-- Cooperatively schedule shells and programs. Only the focused tab receives typing
-- and termination. Timers and device events are delivered to every interested tab.
local function desktop(native,boot)
    local tasks,focus,repaint={},1,true
    local width,height=native.getSize()
    local multi=native.isColor() and (not boot or settings.get("bios.use_multishell"))
    local resume,openTab,switchTab
    local multishell
    local function createTab(title,fn)
        assert(#tasks<32,"Close a tab before opening another")
        local view=multi and window.create(native,1,1,width,height,false) or native
        local child={thread=coroutine.create(fn),fresh=true,title=title,view=view,screen=view,
            dir=dir,path=path,aliases=shell.aliases(),running=title,ready=false}
        local index=#tasks+1
        tasks[index]=child
        repaint=true
        -- A launched program runs up to its first event wait before the caller
        -- resumes. Keep the launching tab's redirect and shell state intact.
        if index>1 then
            local previous,screen,folder,search,shortcuts,program=activeTask,current,dir,path,aliases,running
            resume(child,table.pack())
            activeTask,current,dir,path,aliases,running=previous,screen,folder,search,shortcuts,program
        end
        return index
    end
    local function indexOf(task)
        for i,t in ipairs(tasks) do if task==t then return i end end
    end
    if multi then
        multishell={create=function() return desktop(current,false) end}
        function multishell.getCount() return #tasks end
        function multishell.getCurrent() return indexOf(activeTask) end
        function multishell.getFocus() return focus end
        function multishell.setFocus(i)
            checkArg(1,i,"number")
            if not tasks[i] then return false end
            focus=i repaint=true return true
        end
        function multishell.getTitle(i)
            checkArg(1,i,"number")
            return tasks[i] and tasks[i].title
        end
        function multishell.setTitle(i,title)
            checkArg(1,i,"number") checkArg(2,title,"string")
            if tasks[i] then tasks[i].title=tostring(title) repaint=true end
        end
        function multishell.launch(env,file,...)
            checkArg(1,env,"table") checkArg(2,file,"string")
            local args=table.pack(...)
            local title=fs.getName(file):gsub("%.lua$","")
            return createTab(title,function()
                if not env.require then env.require,env.package=makePackage(env,fs.getDir(file)) end
                running=file
                os.run(env,file,unpack(args,1,args.n))
            end)
        end
        function openTab(...)
            local args=table.pack(...)
            if args.n==0 then return createTab("shell",function() enterShell(false) end) end
            local line=shellLine(...)
            local name=words(line)[1] or "shell"
            if not shell.resolveProgram(name) then printError("Unknown program "..name) return end
            return createTab(fs.getName(name):gsub("%.lua$",""),function() shell.run(line) end)
        end
        function switchTab(n) multishell.setFocus(checkShell(1,n,"number")) end
    end
    local tabAt={}
    local function paintTabs()
        if not multi or not repaint then return end
        repaint=false
        width,height=native.getSize()
        local top=#tasks>1 and height>1 and 2 or 1
        local resized=false
        for i,t in ipairs(tasks) do
            local _,oldTop=t.view.getPosition()
            if i~=focus and t.view.isVisible() then t.view.setVisible(false) end
            local w,h=t.view.getSize()
            if top~=oldTop or width~=w or height+1-top~=h then
                t.view.reposition(1,top,width,height+1-top)
                resized=true
            end
        end
        if top==2 then
            native.setCursorPos(1,1)
            local text,ink,paper="","",""
            tabAt={}
            local function push(i)
                local entry=(" "..i.." "..tasks[i].title:sub(1,12).." ")
                for column=#text+1,#text+#entry do tabAt[column]=i end
                text=text..entry
                ink=ink..(i==focus and "f" or "0"):rep(#entry)
                paper=paper..(i==focus and "9" or "7"):rep(#entry)
            end
            local start=1
            for i=1,focus do
                push(i)
                while #text>width and start<i do
                    local first=#tostring(start)+#tasks[start].title:sub(1,12)+4
                    local remaining={}
                    for column=first,#text do remaining[column-first+1]=tabAt[column] end
                    tabAt=remaining
                    text,ink,paper=text:sub(first),ink:sub(first),paper:sub(first)
                    start=start+1
                end
            end
            for i=focus+1,#tasks do if #text<width then push(i) end end
            local pad=math.max(0,width-#text)
            native.blit(text..(" "):rep(pad),ink..("0"):rep(pad),paper..("7"):rep(pad))
        end
        tasks[focus].view.setVisible(true)
        if resized then os.queueEvent("term_resize") end
    end
    resume=function(t,event)
        activeTask=t
        current,dir,path,aliases,running=t.screen,t.dir,t.path,t.aliases,t.running
        local ok,done=pcall(advanceProcess,t,event)
        if not ok then printError(done) end
        t.screen,t.dir,t.path,t.aliases,t.running=current,dir,path,aliases,running
        t.done,t.fresh=not ok or done,false
    end
    local function reap()
        for i=#tasks,1,-1 do
            if tasks[i].done then
                if multi then tasks[i].view.setVisible(false) end
                table.remove(tasks,i)
                if i<focus or focus>#tasks then focus=math.max(1,focus-1) end
                repaint=true
            end
        end
    end
    local private={line=true,run=true,key=true,key_up=true,char=true,paste=true,glyph_splice=true,terminate=true,
        mouse_click=true,mouse_drag=true,mouse_up=true,mouse_scroll=true,file_transfer=true}
    createTab("shell",function() enterShell(boot) end)
    local function dispatch(event)
        local selected=tasks[focus]
        local name=event[1]
        if name=="term_resize" then repaint=true end
        if #tasks>1 and name:sub(1,6)=="mouse_" and event[4]==1 then
            if name=="mouse_click" and tabAt[event[3]] then shell.switchTab(tabAt[event[3]]) end
        elseif name=="glyph_tab" and multi then
            if event[2]=="NewTab" then
                if #tasks<32 then shell.switchTab(shell.openTab()) else printError("Tab limit reached") end
            else shell.switchTab(focus%#tasks+1) end
        else
            if #tasks>1 and name:sub(1,6)=="mouse_" then event[4]=event[4]-1 end
            for n=1,#tasks do
                local t=tasks[n]
                if not t.done and (not private[name] or t==selected) and accepts(t.filter,name) then resume(t,event) end
            end
        end
        reap()
    end
    local function cycle(event)
        _G.multishell,shell.openTab,shell.switchTab=multishell,openTab,switchTab
        if event.n>0 then dispatch(event) end
        for i=1,#tasks do
            local t=tasks[i]
            if t.fresh then resume(t,table.pack()) end
        end
        reap()
        if #tasks==0 then return false end
        paintTabs()
        local selected=tasks[focus]
        activeTask=selected
        current,dir,path,aliases,running=selected.screen,selected.dir,selected.path,selected.aliases,selected.running
        return true,selected.ready,#tasks==1 and selected.filter or nil
    end
    -- A desktop in a window may be driven by a program, a monitor or a
    -- coroutine. Restore the parent before yielding to its event source.
    local function step(...)
        if boot then return cycle(table.pack(...)) end
        local parent,view,folder,search,shortcuts,program=activeTask,current,dir,path,aliases,running
        local outer,open,switch=_G.multishell,shell.openTab,shell.switchTab
        local ok,live,ready=pcall(cycle,table.pack(...))
        _G.multishell,shell.openTab,shell.switchTab=outer,open,switch
        activeTask,current,dir,path,aliases,running=parent,view,folder,search,shortcuts,program
        if not ok then error(live,0) end
        return live,ready
    end
    return multishell,step
end

installLibraries()
-- Apply server defaults first so saved per-computer choices take precedence.
for pair in _CC_DEFAULT_SETTINGS:gmatch("[^,]+") do
    local key,value=pair:match("^([^=]+)=(.*)$")
    if key then
        if value=="nil" then settings.unset(key)
        else
            if value=="false" then value=false
            elseif value=="true" then value=true
            else value=tonumber(value) or value end
            pcall(settings.set,key,value)
        end
    end
end
settings.load()
if native.isColor() and not settings.get("bios.use_multishell") then rpc("tabs",false) end
local _,step=desktop(native,true)
local ready=false
local draft=""
local event=table.pack()
while true do
    local live,prompt,filter=step(unpack(event,1,event.n))
    if not live then break end
    if ready~=prompt then
        ready=prompt
        if ready then flush() end
        rpc(ready and "ready" or "busy")
    end
    -- Reopening a console needs the selected shell's current line, even
    -- when it was typed entirely by hand. Only completion and history
    -- should move the caret of a field that's already open.
    local line=ready and activeTask.promptText or ""
    if ready and (activeTask.promptEdit or line~=draft) then
        rpc(activeTask.promptEdit and "promptEdit" or "promptDraft",line)
        activeTask.promptEdit=false
    end
    draft=line
    event=nextEvent(filter)
    if ready and (event[1]=="run" or event[1]=="line") then ready=false draft="" rpc("busy") end
end
os.shutdown()
