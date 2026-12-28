-- Each line keeps the image's blit colours. Spaces let the surface below show through.
local filename=...
if not filename or filename=="" then print("Usage: paint <path>") return end
assert(term.isColor(),"Paint needs a Gilded screen")
local path=shell.resolve(filename)
if not fs.exists(path) and not path:find(".",1,true) then
    local suffix=settings.get("paint.default_extension")
    if type(suffix)=="string" and suffix~="" then path=path.."."..suffix end
end
assert(not fs.isDir(path),"Choose a file, not a directory")
local readonly=fs.isReadOnly(path)
local image={}
if fs.exists(path) then
    local f=assert(fs.open(path,"r"))
    while true do
        local row=f.readLine()
        if not row then break end
        image[#image+1]=row:lower():gsub("[^%da-f]"," ")
    end
    f.close()
end

local digits="0123456789abcdef "
local brushes={"0"," "}
local originX,originY=0,0
local w,h,swatch,menu,dirty,confirm
local selected=1
local tools={{1,"Save","s"},{6,"Undo","z"},{11,"Quit","q"}}
local leave={{1,"Save","s"},{6,"Discard","d"},{14,"Back","b"}}
local undo={}
local status=""
local function size()
    w,h=term.getSize()
    assert(w>=19 and h>=10,"Paint needs a larger screen")
    swatch=w-3
end
local function put(x,y,text,ink,paper)
    term.setCursorPos(x,y)
    term.blit(text,ink:rep(#text),paper:rep(#text))
end
local function render()
    local width=swatch-2
    for y=1,h-1 do
        local row=(image[originY+y] or ""):sub(originX+1,originX+width)
        row=row..(" "):rep(width-#row)
        term.setCursorPos(1,y)
        term.blit(row:gsub("%S","_"):gsub(" ","."):gsub("_"," "),("8"):rep(width),row:gsub(" ","7"))
        put(swatch-1,y,"|    ","7","f")
    end
    for i=0,16 do
        local brush=digits:sub(i+1,i+1)
        local letter=(brushes[1]==brush and "L" or " ")..(brushes[2]==brush and "R" or " ")
        if brush==" " then letter=letter:gsub(" ",".") end
        put(swatch+i%2*2,math.floor(i/2)+1,letter,(i<6 or i==8 or i==9) and "f" or "0",i==16 and "7" or brush)
    end
    if h>=12 then put(swatch,11,"L/R ","8","f") end
    local message=confirm and "Save Discard Back" or "Save Undo Quit"
    if not confirm then
        local hint=menu and "S/Z/Q" or status~="" and status or ((dirty and "*" or "")..fs.getName(path))
        message=message.."  "..hint
    end
    put(1,h,(message..(" "):rep(w)):sub(1,w),"f",confirm and "1" or menu and "5" or "9")
    if menu or confirm then
        local choice=(confirm and leave or tools)[selected]
        put(choice[1],h,choice[2],"0","f")
    end
end
local function save()
    if readonly then status="Read only" return end
    local last=#image
    while last>0 and image[last]:match("^%s*$") do last=last-1 end
    local rows={}
    for y=1,last do rows[y]=image[y]:gsub(" +$","") end
    -- Opening an existing picture in write mode would truncate it before
    -- the drive could check whether the larger picture fits.
    local success,why=pcall(fs.writeFile,path,table.concat(rows,"\n")..(last>0 and "\n" or ""))
    if success then
        dirty,status=false,"Saved"
        return true
    end
    status=tostring(why)
end
local function draw(button,x,y)
    if readonly then status="Read only" return end
    local col,line=originX+x,originY+y
    local row=image[line] or ""
    local brush=brushes[button]
    local was=row:sub(col,col)
    if was==brush or was=="" and brush==" " then return end
    undo[#undo+1]={line,row,dirty}
    if #undo>128 then table.remove(undo,1) end
    for i=#image+1,line do image[i]="" end
    image[line]=row:sub(1,col-1)..(" "):rep(math.max(0,col-1-#row))..brush..row:sub(col+1)
    dirty=true
    status=""
end
local function action(key)
    menu=false
    if confirm then
        confirm=false
        if key=="s" then return save() end
        return key=="d"
    end
    if key=="s" then
        if save() then undo={} end
    elseif key=="q" then
        if not dirty then return true end
        confirm,selected=true,3
    elseif key=="z" then
        local before=table.remove(undo)
        if before then image[before[1]],dirty,status=before[2],before[3],"" end
    end
end
local function edit()
    size()
    term.setCursorBlink(false)
    while true do
        render()
        local event,code,x,y=os.pullEvent()
        local key
        if event=="key" then
            if code==keys.leftCtrl or code==keys.rightCtrl then
                if confirm then confirm=false else menu,selected=not menu,1 end
            elseif code==keys.escape then
                if menu then menu=false else key=confirm and "b" or "q" end
            elseif menu or confirm then
                local choices=confirm and leave or tools
                if code==keys.left or code==keys.up then selected=(selected-2)%#choices+1
                elseif code==keys.right or code==keys.down then selected=selected%#choices+1
                elseif code==keys.enter or code==keys.numPadEnter then key=choices[selected][3]
                else
                    for _,choice in ipairs(choices) do
                        if code==keys[choice[3]] then key=choice[3] break end
                    end
                end
            elseif code==keys.left then originX=math.max(0,originX-1)
            elseif code==keys.right then originX=math.min(1024,originX+1)
            elseif code==keys.up then originY=math.max(0,originY-1)
            elseif code==keys.down then originY=math.min(1024,originY+1)
            else key=keys.getName(code) end
        elseif event=="line" then key=code:lower():sub(1,1)
        elseif event=="term_resize" then size()
        elseif (event=="mouse_click" or event=="mouse_drag") and brushes[code] then
            if y==h and event=="mouse_click" then
                if confirm then key=x<=4 and "s" or x<=12 and "d" or "b"
                else key=x<=4 and "s" or x<=9 and "z" or x<=14 and "q" or nil end
            elseif not confirm and x>=swatch and event=="mouse_click" then
                local i=(y-1)*2+math.floor((x-swatch)/2)+1
                if i<=#digits then brushes[code]=digits:sub(i,i) end
            elseif not confirm and x<swatch-1 and y<h and x>0 and y>0 then draw(code,x,y) end
        end
        if key and action(key) then return end
    end
end
local fg,bg,blink=term.getTextColor(),term.getBackgroundColor(),term.getCursorBlink()
local ok,why=pcall(edit)
term.setBackgroundColor(bg)
term.setTextColor(fg)
term.setCursorBlink(blink)
term.clear()
term.setCursorPos(1,1)
if not ok then error(why,0) end
