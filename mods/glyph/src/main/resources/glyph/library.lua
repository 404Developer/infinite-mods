-- Lua streams use the same methods for the console and the virtual drives.
io={}
do
local fileMethods={}
local fileMeta={__index=fileMethods,__name="FILE*",__tostring=function(f)
    return f.handle and "file ("..f.path..")" or "file (closed)"
end}
local function stream(path,handle)
    return setmetatable({handle=handle,path=path},fileMeta)
end
local function valid(f)
    if type(f)~="table" or getmetatable(f)~=fileMeta then
        error("bad argument #1 (FILE expected, got "..type(f)..")",3)
    end
end
local function active(f)
    valid(f)
    if not f.handle then error("attempt to use a closed file",3) end
    return f.handle
end
local function warning(value)
    if not term.isColour() then return write(value) end
    local colour=term.getTextColor()
    term.setTextColor(colors.red)
    local ok,why=pcall(write,value)
    term.setTextColor(colour)
    if not ok then error(why,0) end
end
io.stdin=stream("stdin",{readLine=function() return read() end})
io.stdout=stream("stdout",{write=write,flush=flush})
io.stderr=stream("stderr",{write=warning,flush=flush})
local input,output=io.stdin,io.stdout
local function readNumber(handle)
    local origin=handle.seek()
    local str=handle.readAll()
    local start=str:match("^%s*()")
    local i=str:match("^[+%-]?()",start)
    local hex=str:sub(i,i+1):lower()=="0x"
    local after=str:match(hex and "^0[xX]%x*%.?%x*()" or "^%d*%.?%d*()",i)
    after=str:match(hex and "^[pP][+%-]?%d+()" or "^[eE][+%-]?%d+()",after) or after
    local n=tonumber(str:sub(start,after-1))
    handle.seek("set",origin+(n and after or start)-1)
    return n
end
function io.open(path,mode)
    checkArg(1,path,"string")
    if mode~=nil then checkArg(2,mode,"string") end
    local handle,why=fs.open(path,mode or "r")
    if not handle then return nil,why end
    return stream(path,handle)
end
function io.type(file)
    if type(file)=="table" and getmetatable(file)==fileMeta then
        return file.handle and "file" or "closed file"
    end
end
function fileMethods:close()
    local h=active(self)
    if not h.close then return nil,"attempt to close standard stream" end
    h.close()
    self.handle=nil
    return true
end
function fileMethods:seek(...)
    local h=active(self)
    if not h.seek then return nil,"file is not seekable" end
    return h.seek(...)
end
function fileMethods:flush()
    local h=active(self)
    if h.flush then h.flush() end
    return true
end
-- Drives control their own buffering. Lua callers may still request a policy.
function fileMethods:setvbuf(mode,size) end
function fileMethods:write(...)
    local h=active(self)
    if not h.write then return nil,"file is not writable" end
    for i=1,select("#",...) do
        local value=checkArg(i,select(i,...),"string","number")
        h.write(value)
    end
    return self
end
function fileMethods:read(...)
    local h=active(self)
    if not h.read and not h.readLine then return nil,"Not opened for reading" end
    local count=select("#",...)
    if count==0 then return h.readLine() end
    local result={}
    for i=1,count do
        local mode=select(i,...)
        if type(mode)=="number" then
            if h.read then result[i]=h.read(mode) end
        else
            checkArg(i,mode,"string")
            local first=mode:sub(1,1)=="*" and 2 or 1
            local code=mode:sub(first,first)
            if code=="l" or code=="L" then
                result[i]=h.readLine(code=="L")
            elseif code=="a" then
                if h.readAll then result[i]=h.readAll() or "" end
            elseif code=="n" then
                if h.seek and h.readAll then result[i]=readNumber(h) end
            else error("bad argument #"..i.." (invalid format)",2) end
        end
        if result[i]==nil then break end
    end
    return unpack(result,1,count)
end
function fileMethods:lines(...)
    if not active(self).readLine then return nil,"file is not readable" end
    local formats=table.pack(...)
    return function()
        if not self.handle then error("file is already closed",2) end
        return self:read(unpack(formats,1,formats.n))
    end
end
function io.lines(path,...)
    if path==nil then return input:lines(...) end
    checkArg(1,path,"string")
    local f,why=io.open(path)
    if not f then error(why,2) end
    local iter=f:lines(...)
    local mode=select(1,...)
    local once=mode=="a" or mode=="*a"
    return function()
        if not f.handle then
            if once then once=false return nil end
            error("file is already closed",2)
        end
        local row=table.pack(iter())
        if row[1]==nil or once then f:close() end
        return unpack(row,1,row.n)
    end
end
local function selectStream(file,mode)
    if type(file)=="string" then
        local f,why=io.open(file,mode)
        if not f then error(why,3) end
        return f
    end
    valid(file)
    return file
end
function io.input(f)
    if f~=nil then input=selectStream(f,"r") end
    return input
end
function io.output(f)
    if f~=nil then output=selectStream(f,"wb") end
    return output
end
function io.close(f)
    if f==nil then f=output end
    valid(f)
    return f:close()
end
function io.read(...) return input:read(...) end
function io.write(...) return output:write(...) end
function io.flush() return output:flush() end
end

function fs.find(pattern)
    pattern=fs.combine(pattern)
    if pattern==".." or pattern:sub(1,3)=="../" then error("/"..pattern..": Invalid Path",2) end
    local parts={}
    for part in pattern:gmatch("[^/]+") do parts[#parts+1]=part end
    local result={}
    local function walk(dir,i)
        if not parts[i] then result[#result+1]=dir return end
        local match="^"..parts[i]:gsub("([%[%]%(%)%^%$%%%.%+%-])","%%%1"):gsub("%*",".*"):gsub("%?",".").."$"
        for _,s in ipairs(fs.list(dir)) do
            local path=fs.combine(dir,s)
            if s:match(match) and (i==#parts or fs.isDir(path)) then walk(path,i+1) end
        end
    end
    walk("",1) return result
end
local completionField=dofile("rom/modules/main/cc/expect.lua").field
function fs.complete(partial,location,files,dirs)
    checkArg(1,partial,"string") checkArg(2,location,"string")
    local hidden=true
    if type(files)=="table" then
        dirs=completionField(files,"include_dirs","boolean","nil")
        hidden=completionField(files,"include_hidden","boolean","nil")~=false
        files=completionField(files,"include_files","boolean","nil")
    else
        if files~=nil then checkArg(3,files,"boolean") end
        if dirs~=nil then checkArg(4,dirs,"boolean") end
    end
    partial=partial:gsub("\\","/")
    local ok,path=pcall(fs.combine,partial:sub(1,1)=="/" and "" or location or "",partial:match("^(.*)/") or "")
    if not ok then return {} end
    local prefix=partial:match("[^/]*$")
    local options={}
    local entries=folderEntries(path)
    if entries then
        if partial=="" and dirs~=false then options[1]="." end
        if location~="" and (partial=="" or partial==".") then
            local parent=dirs==false and "../" or ".."
            options[#options+1]=parent:sub(#partial+1)
        end
        for _,entry in ipairs(entries) do
            local dir=entry:sub(-1)=="/"
            local name=dir and entry:sub(1,-2) or entry
            if name:sub(1,#prefix)==prefix and (hidden or name:sub(1,1)~="." or prefix:sub(1,1)==".") then
                local suffix=name:sub(#prefix+1)
                if dir then options[#options+1]=suffix.."/" end
                if suffix~="" and (dir and dirs~=false or not dir and files~=false) then
                    options[#options+1]=suffix
                end
            end
        end
    end
    return options
end

vector=assert(loadfile("rom/apis/vector.lua","t",setmetatable({},{__index=_G})))()

do
    -- Intercept only upward scrolls. A prompt should never consume a visible
    -- line until the player has acknowledged the page.
    local function pages(free,fn,...)
        local output=term.current()
        local proxy=setmetatable({},{__index=output})
        free=math.max(0,math.floor(free or 0))
        function proxy.scroll(n)
            if n<1 then return output.scroll(n) end
            for _=1,n do
                output.scroll(1)
                if free>0 then free=free-1
                else
                    local _,height=output.getSize()
                    local x,y=output.getCursorPos()
                    output.setCursorPos(1,height)
                    output.write("Press a key to continue")
                    local event
                    repeat event=os.pullEvent() until event=="key" or event=="line" or event=="mouse_click"
                    output.setCursorPos(1,height)
                    output.clearLine()
                    output.setCursorPos(x,y)
                end
            end
        end
        term.redirect(proxy)
        local ok,lines=pcall(fn,...)
        term.redirect(output)
        if not ok then error(lines,0) end
        return lines
    end
    function textutils.pagedPrint(text,free)
        if free~=nil then checkArg(2,free,"number") end
        return pages(free,print,text)
    end
    local function columns(paged,...)
        local width,height=term.getSize()
        local cell=math.max(1,width/8)
        for i=1,select("#",...) do
            local row=select(i,...)
            if type(row)=="table" then
                for j,v in pairs(row) do
                    if type(v)~="string" and type(v)~="number" then error("bad argument #"..i.."."..j.." (string expected, got "..type(v)..")",0) end
                    cell=math.max(cell,#tostring(v)+1)
                end
            elseif type(row)~="number" then
                error("bad argument #"..i.." (number or table expected, got "..type(row)..")",0)
            end
        end
        local count=math.max(1,math.floor(width/cell))
        -- Only page after the list fills the display. An old prompt on the
        -- last row must not consume a player's answer to a short file list.
        local breaks=0
        for _,row in ipairs({...}) do
            if type(row)=="number" then term.setTextColor(row)
            elseif #row>0 then
                for i,v in ipairs(row) do
                    if i>1 and (i-1)%count==0 then
                        if paged and breaks>=height-3 then textutils.pagedPrint() else print() end
                        breaks=breaks+1
                    end
                    local _,y=term.getCursorPos()
                    term.setCursorPos(1+math.floor(((i-1)%count)*cell),y)
                    -- Keep long filenames readable on a Pocket screen.
                    if #tostring(v)>width then
                        if paged then pages(math.max(0,height-3-breaks),write,v) else write(v) end
                    else term.write(v) end
                end
                print()
            end
        end
    end
    local function tableOutput(paged,...)
        local colour=term.getTextColor()
        local ok,err=pcall(columns,paged,...)
        term.setTextColor(colour)
        if not ok then error(err,0) end
    end
    function textutils.tabulate(...) return tableOutput(false,...) end
    function textutils.pagedTabulate(...) return tableOutput(true,...) end
end

paintutils={}
function paintutils.parseImage(s)
    checkArg(1,s,"string")
    local a={}
    for line in (s:gsub("\r",""):gsub("\n$","").."\n"):gmatch("([^\n]*)\n") do
        local row={}
        for c in line:gmatch(".") do row[#row+1]=colors.fromBlit(c) or 0 end
        a[#a+1]=row
    end
    return a
end
function paintutils.loadImage(path)
    checkArg(1,path,"string")
    local f=io.open(path) if not f then return nil end
    local picture=paintutils.parseImage(f:read("*a")) f:close()
    return picture
end
function paintutils.drawPixel(x,y,c)
    checkArg(1,x,"number") checkArg(2,y,"number")
    if c~=nil then checkArg(3,c,"number") end
    if c then term.setBackgroundColor(c) end
    term.setCursorPos(x,y) term.write(" ")
end
function paintutils.drawImage(picture,x,y)
    checkArg(1,picture,"table") checkArg(2,x,"number") checkArg(3,y,"number")
    for j,row in ipairs(picture) do
        for i,c in ipairs(row) do if c>0 then paintutils.drawPixel(x+i-1,y+j-1,c) end end
    end
end
function paintutils.drawLine(x,y,x2,y2,c)
    checkArg(1,x,"number") checkArg(2,y,"number") checkArg(3,x2,"number") checkArg(4,y2,"number")
    if c~=nil then checkArg(5,c,"number") end
    local dx,dy=x2-x,y2-y
    local n=math.max(math.abs(dx),math.abs(dy),1)
    for i=0,n do paintutils.drawPixel(math.floor(x+dx*i/n+.5),math.floor(y+dy*i/n+.5),c) end
end
local function rectangle(x,y,x2,y2,c,filled)
    if c then term.setBackgroundColor(c) end
    local ink=colors.toBlit(term.getBackgroundColor())
    local left,right=math.floor(math.min(x,x2)),math.floor(math.max(x,x2))
    local top,bottom=math.floor(math.min(y,y2)),math.floor(math.max(y,y2))
    local cols,rows=term.getSize()
    local function span(column,row,finish)
        local start=math.max(1,column)
        local n=math.min(cols,finish)-start+1
        if n>0 then
            term.setCursorPos(start,row)
            term.blit((" "):rep(n),ink:rep(n),ink:rep(n))
        end
    end
    for row=math.max(1,top),math.min(rows,bottom) do
        if filled or row==top or row==bottom then span(left,row,right)
        else span(left,row,left) span(right,row,right) end
    end
end
function paintutils.drawBox(x,y,x2,y2,c)
    checkArg(1,x,"number") checkArg(2,y,"number") checkArg(3,x2,"number") checkArg(4,y2,"number")
    if c~=nil then checkArg(5,c,"number") end
    rectangle(x,y,x2,y2,c,false)
end
function paintutils.drawFilledBox(x,y,x2,y2,c)
    checkArg(1,x,"number") checkArg(2,y,"number") checkArg(3,x2,"number") checkArg(4,y2,"number")
    if c~=nil then checkArg(5,c,"number") end
    rectangle(x,y,x2,y2,c,true)
end

window={}
function window.create(parent,left,top,width,height,show)
    checkArg(1,parent,"table") checkArg(2,left,"number") checkArg(3,top,"number")
    checkArg(4,width,"number") checkArg(5,height,"number")
    if show~=nil then checkArg(6,show,"boolean") end
    if parent==term then error("term is not a recommended redirect target, try term.current() instead",2) end
    left,top,width,height=math.floor(left),math.floor(top),math.floor(width),math.floor(height)
    local rows,fg,bg,x,y,blink={},1,32768,1,1,false
    local visible=show~=false
    local w={}
    -- A hidden tab owns its colours, even when several tabs share one panel.
    local swatches={}
    for n=0,15 do
        local key=2^n
        swatches[key]={(parent.getPaletteColour or parent.getPaletteColor)(key)}
    end
    local function blank()
        return {(" "):rep(width),colors.toBlit(fg):rep(width),colors.toBlit(bg):rep(width)}
    end
    local function placeCursor()
        if x<1 or x>width or y<1 or y>height then parent.setCursorPos(0,0)
        else parent.setCursorPos(left+x-1,top+y-1) end
    end
    function w.restoreCursor()
        if not visible then return end
        parent.setCursorBlink(blink)
        parent.setTextColor(fg)
        placeCursor()
    end
    local function draw(i)
        if visible and rows[i] then parent.setCursorPos(left,top+i-1) parent.blit(unpack(rows[i])) end
    end
    local function render(restorePalette)
        if not visible then return end
        for i=1,height do draw(i) end
        if restorePalette then
            local change=parent.setPaletteColour or parent.setPaletteColor
            for c,rgb in pairs(swatches) do change(c,unpack(rgb)) end
        end
        w.restoreCursor()
    end
    function w.redraw() render(true) end
    function w.getLine(i)
        checkArg(1,i,"number")
        if not rows[i] then error("Line is out of range.",2) end
        return unpack(rows[i])
    end
    function w.getPosition() return left,top end
    function w.getSize() return width,height end
    function w.isVisible() return visible end
    function w.setVisible(on) visible=checkArg(1,on,"boolean") w.redraw() end
    function w.getCursorPos() return x,y end
    function w.setCursorPos(a,b)
        checkArg(1,a,"number") checkArg(2,b,"number")
        x,y=math.floor(a),math.floor(b)
        if visible then placeCursor() end
    end
    function w.setCursorBlink(on) blink=checkArg(1,on,"boolean") w.restoreCursor() end
    function w.getCursorBlink() return blink end
    local function channel(c)
        if c<1 or c>65535 or c~=c then error("Colour out of range",3) end
        return 2^paletteIndex(c)
    end
    function w.setTextColor(c)
        fg=channel(checkArg(1,c,"number"))
        if visible then parent.setTextColor(fg) end
    end
    function w.getTextColor() return fg end
    function w.setBackgroundColor(c) bg=channel(checkArg(1,c,"number")) end
    function w.getBackgroundColor() return bg end
    w.getTextColour,w.setTextColour=w.getTextColor,w.setTextColor
    w.getBackgroundColour,w.setBackgroundColour=w.getBackgroundColor,w.setBackgroundColor
    w.isColor,w.isColour=parent.isColor,parent.isColor
    function w.setPaletteColor(c,r,g,b)
        c=channel(checkArg(1,c,"number"))
        checkArg(2,r,"number")
        if g==nil and b==nil then r,g,b=colors.unpackRGB(r)
        else checkArg(3,g,"number") checkArg(4,b,"number") end
        swatches[c]={r,g,b}
        if visible then return (parent.setPaletteColour or parent.setPaletteColor)(c,r,g,b) end
    end
    function w.getPaletteColor(c) return unpack(swatches[channel(checkArg(1,c,"number"))]) end
    w.getPaletteColour,w.setPaletteColour=w.getPaletteColor,w.setPaletteColor
    function w.clear() for j=1,height do rows[j]=blank() end render(false) end
    function w.clearLine() if rows[y] then rows[y]=blank() draw(y) w.restoreCursor() end end
    function w.scroll(n)
        n=math.floor(checkArg(1,n,"number"))
        local nextRows={}
        for j=1,height do nextRows[j]=rows[j+n] or blank() end
        rows=nextRows render(false)
    end
    function w.blit(text,ink,paper)
        checkArg(1,text,"string") checkArg(2,ink,"string") checkArg(3,paper,"string")
        if #text~=#ink or #text~=#paper then error("Arguments must be the same length",2) end
        local l,r=math.max(1,x),math.min(width,x+#text-1)
        if l<=r and rows[y] then
            for i,s in ipairs({text,ink:lower(),paper:lower()}) do
                local a=rows[y][i]
                rows[y][i]=a:sub(1,l-1)..s:sub(l-x+1,r-x+1)..a:sub(r+1)
            end
            draw(y)
        end
        x=x+#text w.restoreCursor()
    end
    function w.write(s)
        s=tostring(s)
        w.blit(s,colors.toBlit(fg):rep(#s),colors.toBlit(bg):rep(#s))
    end
    function w.reposition(a,b,newWidth,newHeight,newParent)
        checkArg(1,a,"number") checkArg(2,b,"number")
        if newWidth~=nil or newHeight~=nil then
            newWidth=math.floor(checkArg(3,newWidth,"number"))
            newHeight=math.floor(checkArg(4,newHeight,"number"))
        end
        if newParent~=nil then checkArg(5,newParent,"table") end
        left,top=math.floor(a),math.floor(b)
        parent=newParent or parent
        width,height=newWidth or width,newHeight or height
        local resized={}
        for i=1,height do
            resized[i]=blank()
            if rows[i] then
                for j=1,3 do resized[i][j]=(rows[i][j]..resized[i][j]):sub(1,width) end
            end
        end
        rows=resized w.redraw()
    end
    w.clear()
    return w
end

keys={space=32,enter=257,escape=256,tab=258,backspace=259,right=262,left=263,down=264,up=265,
      delete=261,home=268,["end"]=269,leftShift=340,rightShift=344,leftCtrl=341,rightCtrl=345}
for i=65,90 do keys[string.char(i+32)]=i end
for i=1,25 do keys["f"..i]=289+i end
for i=0,9 do keys["numPad"..i]=320+i end
for name,code in pairs({apostrophe=39,comma=44,minus=45,period=46,slash=47,semicolon=59,equals=61,
    leftBracket=91,backslash=92,rightBracket=93,grave=96,world1=161,world2=162,insert=260,pageUp=266,
    pageDown=267,capsLock=280,scrollLock=281,numLock=282,printScreen=283,pause=284,numPadDecimal=330,
    numPadDivide=331,numPadMultiply=332,numPadSubtract=333,numPadAdd=334,numPadEnter=335,numPadEqual=336,
    leftAlt=342,leftSuper=343,rightAlt=346,rightSuper=347,menu=348}) do keys[name]=code end
for i,key in ipairs(names("zero one two three four five six seven eight nine")) do keys[key]=47+i end
keys["return"]=keys.enter
function keys.getName(n)
    checkArg(1,n,"number")
    if n==keys.enter then return "enter" end
    for k,v in pairs(keys) do if v==n then return k end end
end
