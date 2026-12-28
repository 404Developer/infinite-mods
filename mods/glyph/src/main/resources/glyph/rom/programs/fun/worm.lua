-- A glowworm winds through a lantern garden. Each seed adds a glowing segment.
local A=require("glyph.arcade")
local c=colors
local classic=(...)=="classic"
local turns={left={-1,0},right={1,0},up={0,-1},down={0,1}}
turns.a,turns.d,turns.w,turns.s=turns.left,turns.right,turns.up,turns.down
A.play("worm","Lantern Garden",function(wait,best,fit)
    if not fit(16,9) then return 0 end
    local cadence
    if classic then
        local speed=A.chooseSpeed("Lantern Garden",3,wait,2)
        if not speed then return end
        cadence=({.2,.1,.04})[speed]
    end
    local w,h=term.getSize()
    fit(w,h)
    local body,seed,dx,dy,score,paused,over
    local function empty(x,y,skipTail)
        for i=1,#body-(skipTail and 1 or 0) do
            if body[i][1]==x and body[i][2]==y then return false end
        end
        return true
    end
    local function reset()
        local x,y=math.floor(w/2),math.floor(h/2)+1
        body={{x,y},{x-1,y},{x-2,y}}
        seed={x+3,y}
        dx,dy,score,paused,over=1,0,0,false,false
    end
    local function draw()
        A.fill(1,1,w,1,c.cyan)
        A.at(2,1,"Glow "..score.."  Best "..best,c.black,c.cyan)
        A.fill(1,2,w,h-2,c.gray)
        A.fill(2,3,w-2,h-4,c.black)
        A.at(1,h,"Arrows  P pause  Q quit",c.lightGray)
        for i=#body,1,-1 do
            local b=body[i]
            A.at(b[1],b[2],i==1 and "@" or "o",c.black,i==1 and c.white or i%2==0 and c.lime or c.green)
        end
        A.at(seed[1],seed[2],"*",c.black,c.yellow)
        if paused then A.banner("Garden asleep","P to resume",w,h) end
        if over then A.banner(over,"R retry   Q quit",w,h) end
    end
    local function move(x,y)
        if x<2 or x>w-1 or y<3 or y>h-2 or not empty(x,y,true) then over="Vines tangled" return end
        table.insert(body,1,{x,y})
        if seed[1]~=x or seed[2]~=y then table.remove(body) return end
        score=score+1 best=math.max(best,score)
        local width,height=w-2,h-4
        local offset=math.random(width*height)
        for i=1,width*height do
            local p=(offset+i)%(width*height)
            local a,b=p%width+2,math.floor(p/width)+3
            if empty(a,b) then seed={a,b} return end
        end
        over="All lanterns lit"
    end
    reset()
    local nextDir
    while true do
        draw()
        local delay
        if not paused and not over then delay=cadence or math.max(.08,.28-.012*score) end
        local key,x,y=wait(delay)
        if key=="q" or key=="escape" then return score,best
        elseif over then if key=="r" then reset() nextDir=nil end
        elseif key=="p" or key=="space" then paused=not paused
        elseif not paused then
            if key=="tap" then
                local vx,vy=x-body[1][1],y-body[1][2]
                if math.abs(vx)>math.abs(vy) then key=vx<0 and "left" or "right"
                else key=vy<0 and "up" or "down" end
            end
            local dir=turns[key]
            if dir and (dir[1]~=-dx or dir[2]~=-dy) then nextDir=dir end
            if key=="tick" then
                if nextDir then dx,dy=table.unpack(nextDir) nextDir=nil end
                move(body[1][1]+dx,body[1][2]+dy)
            end
        end
    end
end)
