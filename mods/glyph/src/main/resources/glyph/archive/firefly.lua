-- Catch the lights. Copy this file and try a different goal.
local goal=6
local w,h=term.getSize()
if w<12 or h<4 then print("Need 12 x 4 or more") return end
local x,y=math.ceil(w/2),math.ceil(h/2)
local score=0
local tx,ty
local function light()
    repeat
        tx=math.random(w)
        ty=math.random(2,h-1)
    until tx~=x or ty~=y
end
local function draw(x,y,c,s)
    term.setCursorPos(x,y)
    term.setTextColor(term.isColor() and c or colors.white)
    term.write(s)
end
local fg,bg=term.getTextColor(),term.getBackgroundColor()
term.setBackgroundColor(colors.black)
light()
local ok,err=pcall(function()
    while score<goal do
        term.clear()
        draw(1,1,colors.lime,"Lights "..score.."/"..goal)
        draw(1,h,colors.lightGray,"Arrows  Q quit")
        draw(tx,ty,colors.yellow,"*")
        draw(x,y,colors.cyan,"@")
        local _,k=os.pullEvent("key")
        if k==keys.q then return
        elseif k==keys.left then x=math.max(1,x-1)
        elseif k==keys.right then x=math.min(w,x+1)
        elseif k==keys.up then y=math.max(2,y-1)
        elseif k==keys.down then y=math.min(h-1,y+1) end
        if x==tx and y==ty then
            score=score+1
            light()
        end
    end
end)
term.setTextColor(fg)
term.setBackgroundColor(bg)
term.clear()
term.setCursorPos(1,1)
if not ok then error(err,0) end
print(score==goal and "All lights found!" or ("Caught "..score.." of "..goal))
