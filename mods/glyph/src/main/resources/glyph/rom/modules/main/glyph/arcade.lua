local A={}
local c=colors
function A.at(x,y,text,ink,paper)
    term.setCursorPos(x,y)
    term.setTextColor(ink or c.white)
    term.setBackgroundColor(paper or c.black)
    term.write(text)
end
function A.fill(x,y,w,h,paper)
    local line=(" "):rep(w)
    for j=y,y+h-1 do A.at(x,j,line,nil,paper) end
end
function A.banner(text,sub,w,h)
    if not w then w,h=term.getSize() end
    local y=math.floor(h/2)
    A.fill(1,y-1,w,4,c.gray)
    A.at(math.floor((w-#text)/2)+1,y,text,c.yellow,c.gray)
    A.at(math.floor((w-#sub)/2)+1,y+1,sub,c.white,c.gray)
end
-- The extra speed picker is opt-in. The short commands still start at once.
local numbers={one=1,two=2,three=3,four=4,five=5,six=6,seven=7,eight=8,nine=9}
function A.chooseSpeed(title,steps,wait,initial)
    local speed,quit=initial or 1,false
    while true do
        local w,h=term.getSize()
        local x,y=math.floor((w-16)/2)+1,math.floor((h-9)/2)+1
        term.setBackgroundColor(c.black)
        term.clear()
        A.at(math.floor((w-#title)/2)+1,y,title,c.cyan)
        A.at(x,y+2," <   Speed "..speed.."   >",c.yellow)
        for i=1,steps do
            A.at(x+math.floor((16-steps)/2)+i-1,y+3," ",nil,i<=speed and c.orange or c.gray)
        end
        A.at(x,y+5," Start ",c.black,quit and c.gray or c.lime)
        A.at(x+10,y+5," Quit ",c.black,quit and c.orange or c.gray)
        A.at(x,y+7,"Enter to choose",c.lightGray)
        local key,mx,my=wait()
        if key=="tap" then
            if my==y+2 or my==y+3 then key=mx<x+8 and "left" or "right"
            elseif my==y+5 and mx>=x and mx<x+16 then quit=mx>=x+9 key="enter" end
        end
        local n=numbers[key] or tonumber(key:match("^numPad(%d)$")) or tonumber(key)
        if key=="q" or key=="escape" then return end
        if key=="enter" or key=="numPadEnter" or key=="space" then
            if not quit then term.clear() return speed end
            return
        elseif n and n>=1 and n<=steps and n%1==0 then speed,quit=n,false
        elseif key=="left" or key=="a" then speed,quit=math.max(1,speed-1),false
        elseif key=="right" or key=="d" then speed,quit=math.min(steps,speed+1),false
        elseif key=="up" or key=="w" then
            if steps==3 then speed=math.max(1,speed-1) else quit=not quit end
        elseif key=="down" or key=="s" then
            if steps==3 then speed=math.min(steps,speed+1) else quit=not quit end
        end
    end
end
local function best(path)
    local file=fs.open(path,"r")
    if not file then return 0 end
    local n=tonumber(file.readLine() or "")
    file.close()
    return n and n>=0 and n%1==0 and n or 0
end
function A.play(id,title,run)
    local paper,ink,cursor=term.getBackgroundColor(),term.getTextColor(),term.getCursorBlink()
    local path=".arcade/"..id
    local record=best(path)
    local timer,interval
    local function cancel()
        if timer then os.cancelTimer(timer) timer=nil end
    end
    local function input()
        while true do
            local event,code,x,y=os.pullEvent()
            if event=="timer" and code==timer then timer=nil return "tick" end
            if event=="term_resize" then return "resize" end
            if event=="key" then
                local key=keys.getName(code)
                if key then return key end
            elseif event=="mouse_click" then return code==2 and "alt" or "tap",x,y
            elseif event=="line" then return code:lower() end
        end
    end
    -- Keep the running game and its timer separate. A smaller window must
    -- never advance a hidden board or let a click through to a hidden cell.
    local minWidth,minHeight
    local function clear()
        term.setBackgroundColor(c.black)
        term.clear()
    end
    local function fit(width,height)
        minWidth,minHeight=width,height
        while true do
            local w,h=term.getSize()
            if w>=width and h>=height then return true end
            cancel()
            clear()
            local x,y=math.max(1,math.floor((w-13)/2)+1),math.max(1,math.floor(h/2))
            A.at(x,y,"Resize "..width.."x"..height,c.yellow)
            if h>1 then A.at(x,y+1,"Q quit",c.white) end
            local key=input()
            if key=="q" or key=="escape" then return false end
            if key=="resize" then clear() end
        end
    end
    local function wait(seconds)
        if seconds~=interval then cancel() interval=seconds end
        if seconds and not timer then timer=os.startTimer(seconds) end
        local key,x,y=input()
        if key=="resize" and minWidth then
            if not fit(minWidth,minHeight) then return "q" end
            clear()
        end
        return key,x,y
    end
    term.setCursorBlink(false)
    clear()
    local ok,score,high=pcall(run,wait,record,fit)
    cancel()
    term.setBackgroundColor(paper)
    term.setTextColor(ink)
    term.setCursorBlink(cursor)
    term.clear()
    term.setCursorPos(1,1)
    if not ok then error(score,0) end
    if score then
        local value=math.max(score,high or 0)
        if value>record and not pcall(fs.writeFile,path,tostring(value)) then
            printError("Could not save record")
        end
    end
    print(title,score or 0)
end
return A
