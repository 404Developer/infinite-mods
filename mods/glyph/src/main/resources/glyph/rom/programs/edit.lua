-- The screen editor works with the terminal, tabs and redirected touch displays.
local first,second=...
local name=first=="--screen" and second or first
if not name or name=="" or name=="--screen" then print("Usage: edit <path>") return end
local path=shell.resolve(name)
if not fs.exists(path) and not path:find(".",1,true) then
    local suffix=settings.get("edit.default_extension")
    if type(suffix)=="string" and suffix~="" then path=path.."."..suffix end
end
assert(not fs.isDir(path),"Choose a file")
local readonly=fs.isReadOnly(path)
local menu=require("cc.internal.menu")
local actions=menu.create({"Save","Run","Undo","Redo","Print","Exit"})
local lexer=require("cc.internal.syntax.lexer")
local tokens=require("cc.internal.syntax.parser").tokens
local run=require("cc.internal.edit_runner")
local contents=""
if fs.exists(path) then
    local input=assert(fs.open(path,"r"))
    contents=input.readAll():gsub("\r\n","\n")
    input.close()
end
local saved=contents
local cursor,top,left=1,1,1
local rows,undo,redo=nil,{},{}
local width,height,visible,line,column,preferred
local status,choosing,confirm,done="",false,false,false
local suggestions,selected={},1
local suggestionRows,suggestionCursor,scrolled
local function index()
    if not rows then
        rows={1}
        for i in contents:gmatch("\n()") do rows[#rows+1]=i end
    end
    local low,high=1,#rows
    while low<high do
        local mid=math.ceil((low+high)/2)
        if cursor<rows[mid] then high=mid-1 else low=mid end
    end
    line,column=low,cursor-rows[low]+1
end
local function last(i) return (rows[i+1] or #contents+2)-1 end
local function apply(change,reverse)
    local old,new=change.old,change.new
    if reverse then old,new=new,old end
    contents=contents:sub(1,change.start-1)..new..contents:sub(change.start+#old)
    cursor=reverse and change.cursor or change.start+#new
    rows=nil
end
local function replace(start,n,insert)
    if readonly then status="Read only" return end
    if #contents-n+#insert>1000000 then status="File too large" return end
    local change={start=start,cursor=cursor,old=contents:sub(start,start+n-1),new=insert}
    undo[#undo+1]=change
    if #undo>96 then table.remove(undo,1) end
    redo={}
    apply(change,false)
end
local function travel(to)
    preferred=preferred or column
    to=math.min(#rows,math.max(1,to))
    cursor=math.min(last(to),rows[to]+preferred-1)
end
local function reset()
    term.setTextColor(colors.white)
    term.setBackgroundColor(colors.black)
    term.setCursorBlink(false)
    term.clear()
    term.setCursorPos(1,1)
end

local coloursByKind={[tokens.STRING]="d",[tokens.COMMENT]="8",[tokens.NUMBER]="3",[tokens.ERROR]="e"}
for k in ("AND BREAK DO ELSE ELSEIF END FALSE FOR FUNCTION GOTO IF IN LOCAL NIL NOT OR REPEAT RETURN THEN TRUE UNTIL WHILE"):gmatch("%S+") do
    coloursByKind[tokens[k]]="1"
end
local silent={report=function() end}
local function drawLine(text)
    text=text:gsub("\t"," ")
    if not term.isColor() then term.write(text) return end
    local palette={}
    local pos=1
    while pos<=#text do
        local kind,first,stop=lexer.lex_one(silent,text,pos)
        if not kind then palette[#palette+1]=("0"):rep(#text-pos+1) break end
        stop=math.min(stop,#text)
        palette[#palette+1]=("0"):rep(first-pos)
        palette[#palette+1]=(coloursByKind[kind] or "0"):rep(stop-first+1)
        pos=stop+1
    end
    term.blit(text,table.concat(palette),("f"):rep(#text))
end
-- A completion belongs to one insertion point. Redrawing the menu, a key
-- release or a resize must not undo the player's choice.
local function suggest()
    if rows==suggestionRows and cursor==suggestionCursor then return end
    suggestionRows,suggestionCursor=rows,cursor
    suggestions,selected={},1
    if readonly or cursor~=last(line) or not settings.get("edit.autocomplete",true) then return end
    local word=contents:sub(rows[line],cursor-1):reverse():match("^[%w_.:]+")
    if word then suggestions=textutils.complete(word:reverse(),_ENV) end
end
local function refresh()
    width,height=term.getSize()
    visible=math.max(1,height-2)
    index()
    left=math.max(1,math.min(column,math.max(left,column-width+1)))
    if not scrolled then top=math.min(line,math.max(top,line-visible+1)) end
    top=math.max(1,math.min(top,#rows-visible+1))
    suggest()
    local completion=suggestions[selected]
    reset()
    for i=top,math.min(top+visible-1,#rows) do
        term.setCursorPos(1,i-top+1)
        local p=rows[i]+left-1
        local text=contents:sub(p,math.min(last(i)-1,p+width-1))
        drawLine(text)
        if i==line and completion then
            term.setTextColor(colors.gray)
            term.write(completion:sub(1,width-#text))
            term.setTextColor(colors.white)
        end
    end
    term.setCursorPos(1,math.max(1,height-1))
    term.setTextColor(colors.yellow)
    local loc=line..","..column.." "..(readonly and "RO " or contents~=saved and "* " or "")..fs.getName(path)
    term.write((status~="" and status or loc):sub(1,width))
    term.setTextColor(colors.white)
    local current=actions.selected
    if not choosing then actions.selected=0 end
    menu.draw(actions)
    actions.selected=current
    local onScreen=line>=top and line<top+visible
    if onScreen then term.setCursorPos(column-left+1,line-top+1) end
    term.setCursorBlink(onScreen and not choosing)
end

local function printPages()
    local p=assert(peripheral.find("printer"),"Attach a Press")
    local w,h=25,21
    local count=0
    for i,start in ipairs(rows) do
        local limit=last(i)-1
        repeat
            if count%h==0 then
                assert(p.newPage(),"Load paper and ink")
                w,h=p.getPageSize()
                p.setPageTitle(fs.getName(path))
            end
            p.setCursorPos(1,count%h+1)
            p.write(contents:sub(start,math.min(limit,start+w-1)))
            count=count+1
            if count%h==0 then assert(p.endPage(),"Empty the Press tray") end
            start=start+w
        until start>limit
    end
    if count%h~=0 then assert(p.endPage(),"Empty the Press tray") end
    return "Printed "..math.ceil(count/h).." page(s)"
end
local function action(n)
    choosing=false
    if n~=6 then confirm=false end
    if n==1 then
        if readonly then status="Read only" return end
        local ok,why=pcall(fs.writeFile,path,contents)
        if ok then saved=contents status="Saved "..fs.getName(path) else status=tostring(why) end
    elseif n==2 then
        reset()
        run(fs.getName(path),path,contents)
        print("Press a key to return to the editor.")
        repeat local event=os.pullEvent() until event=="key" or event=="mouse_click" or event=="line"
    elseif n==3 or n==4 then
        local a,b=undo,redo
        if n==4 then a,b=b,a end
        local change=table.remove(a)
        if change then apply(change,n==3) b[#b+1]=change end
    elseif n==5 then
        local ok,message=pcall(printPages)
        status=ok and message or tostring(message):gsub("^.-:%d+: ","")
    elseif n==6 then
        if contents==saved or confirm then done=true
        else confirm=true status="Unsaved. Exit again to discard." end
    end
end
local function edit()
    while not done do
        refresh()
        local event,key,x,y=os.pullEvent()
        if event~="key_up" then
            status=""
            if event=="key" and key==keys.numPadEnter then key=keys.enter end
            if event=="paste" then choosing=false end
            if event=="key" or event=="char" or event=="paste" or event=="mouse_click" then
                scrolled=false
            end
            if event=="key" and (key==keys.leftCtrl or key==keys.rightCtrl) then
                choosing=not choosing
            elseif choosing or event=="mouse_click" and y==height then
                local n=menu.handle_index(actions,event,key,x,y)
                if n then action(n) elseif n==false then choosing=false end
            elseif event=="key" and key==keys.escape then action(6)
            else
                confirm=false
                local oldPreferred=preferred
                preferred=nil
                if event=="char" or event=="paste" then
                    replace(cursor,0,(key:gsub("\r\n?","\n")))
                elseif event=="mouse_click" and key==1 and y<=visible then
                    local row=math.min(#rows,top+y-1)
                    cursor=math.min(last(row),rows[row]+math.max(0,x+left-2))
                elseif event=="mouse_scroll" then
                    -- Scroll the view independently. A click uses the scrolled
                    -- row, while typing returns to the existing insertion point.
                    top=top+key
                    scrolled=true
                elseif event=="key" then
                    if key==keys.f2 then action(1)
                    elseif key==keys.f5 then action(2)
                    elseif #suggestions>0 and (key==keys.up or key==keys.down) then
                        selected=(selected-1+(key==keys.up and -1 or 1))%#suggestions+1
                    elseif key==keys.left then cursor=math.max(1,cursor-1)
                    elseif key==keys.right and suggestions[selected] then replace(cursor,0,suggestions[selected])
                    elseif key==keys.right then cursor=math.min(#contents+1,cursor+1)
                    elseif key==keys.home then cursor=rows[line]
                    elseif key==keys["end"] then cursor=last(line)
                    elseif key==keys.up or key==keys.down or key==keys.pageUp or key==keys.pageDown then
                        preferred=oldPreferred
                        travel(line+(key==keys.up and -1 or key==keys.down and 1 or key==keys.pageUp and -visible or visible))
                    elseif key==keys.backspace and cursor>1 then
                        local n=1
                        if column>4 and contents:sub(cursor-4,cursor-1)=="    "
                            and not contents:sub(rows[line],cursor-1):find("%S") then n=4 end
                        replace(cursor-n,n,"")
                    elseif key==keys.delete and cursor<=#contents then replace(cursor,1,"")
                    elseif key==keys.enter then
                        local indent=contents:sub(rows[line],last(line)-1):match("^[ \t]*")
                        replace(cursor,0,"\n"..indent)
                    elseif key==keys.tab then replace(cursor,0,suggestions[selected] or "    ") end
                end
            end
        end
    end
end
local ok,err=pcall(edit)
reset()
if not ok then error(err,0) end
