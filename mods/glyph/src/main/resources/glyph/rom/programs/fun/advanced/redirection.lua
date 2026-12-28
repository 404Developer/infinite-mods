-- Guide a spark through the ruined city. Brass tiles turn the moving spark.
local A=require("glyph.arcade")
local c=colors
local start=tonumber((...) or "")
local moves={{0,1,"v"},{1,0,">"},{0,-1,"^"},{-1,0,"<"}}
local function cell(x,y) return y*100+x end
local function map(stage)
    local f=assert(fs.open("rom/programs/fun/advanced/levels/"..(stage-1)..".dat","r"))
    local code=f.readLine()
    f.close()
    local grid,x,y,limit={},1,1,0
    grid[cell(x,y)]=true
    for dir,amount in code:gmatch("([RDLU])(%d+)") do
        local d=moves[({D=1,R=2,U=3,L=4})[dir]]
        for i=1,tonumber(amount) do
            x,y=x+d[1],y+d[2]
            assert(x>=1 and x<=11 and y>=1 and y<=8,"Invalid track")
            grid[cell(x,y)]=true
        end
        limit=limit+1
    end
    assert(x==11 and y==8,"Track missed the beacon")
    for j=1,8 do
        for i=1,11 do
            if (i*13+j*7+stage*3+i*j)%9<3 then grid[cell(i,j)]=true end
        end
    end
    return grid,limit-1
end
A.play("redirection","Beacon Run",function(wait,best,fit)
    local stage=start or math.min(13,best+1)
    assert(stage>=1 and stage<=13 and stage%1==0,"Choose a puzzle from 1 to 13")
    if not fit(24,12) then return best end
    local grid,budget,tiles,seen,sx,sy,dx,dy,state,cx,cy
    local speeds={.18,.09,.05}
    local rates={"Slow","Normal","Fast"}
    local rate,paused=2,false
    local function reset()
        grid,budget=map(stage)
        tiles,seen={},{}
        sx,sy,dx,dy,cx,cy=1,1,1,0,2,1
        state="aim" paused=false
    end
    local function steer(x,y,erase)
        local id=cell(x,y)
        if not grid[id] or id==101 or id==811 then return end
        cx,cy=x,y
        if erase or tiles[id]==4 then
            if tiles[id] then tiles[id]=nil budget=budget+1 end
        elseif tiles[id] then tiles[id]=tiles[id]+1
        elseif budget>0 then tiles[id]=1 budget=budget-1 end
    end
    local function step()
        local id=cell(sx,sy)
        if tiles[id] then
            local move=moves[tiles[id]]
            dx,dy=move[1],move[2]
        end
        local face=id*10+dx+dy*3
        seen[face]=true
        sx,sy=sx+dx,sy+dy
        if sx==11 and sy==8 then state="won" best=math.max(best,stage)
        elseif not grid[cell(sx,sy)] or seen[cell(sx,sy)*10+dx+dy*3] then state="lost" end
    end
    reset()
    while true do
        local w,h=term.getSize()
        local left,top=math.floor((w-22)/2)+1,3
        A.fill(1,1,w,h,c.black)
        A.at(1,1," Beacon "..stage.." / 13   Turns "..budget,c.black,c.cyan)
        A.at(w,1,"X",c.white,c.red)
        if state=="run" then A.at(1,2,paused and "P Resume" or "P Pause",c.lime) end
        A.at(10,2,"F "..rates[rate],c.orange)
        for y=1,8 do
            for x=1,11 do
                local id=cell(x,y)
                local ch,fg,bg="  ",c.lightGray,c.gray
                if grid[id] then ch,bg=" .",c.black end
                if x==11 and y==8 then ch,fg,bg="<>",c.black,c.lime end
                if tiles[id] then ch,fg,bg=moves[tiles[id]][3].." ",c.black,c.orange end
                if x==cx and y==cy and state=="aim" then fg,bg=c.black,c.lightBlue end
                if x==sx and y==sy then ch,fg,bg="* ",c.black,c.yellow end
                A.at(left+(x-1)*2,top+y-1,ch,fg,bg)
            end
        end
        local msg=({aim="Tap turn   Enter cycle",run="Sending spark",lost="Blocked   Tap to retry",
            won=stage==13 and "City lit!  Q finish" or "Lit!  Tap for next"})[state]
        A.at(1,h-1,msg,c.yellow)
        A.at(1,h," Launch   Reset   Quit ",c.black,c.lightGray)
        local key,x,y=wait(state=="run" and not paused and speeds[rate] or nil)
        local click=key=="tap" or key=="alt"
        if click then
            if y==1 and x==w then key="q"
            elseif y==2 and x<=8 and state=="run" then key="p"
            elseif y==2 and x>=10 and x<=17 then key="f"
            elseif y==h then key=x<10 and "space" or x<18 and "r" or "q"
            end
            click=key=="tap" or key=="alt"
        end
        if key=="q" or key=="escape" then return best
        elseif key=="r" then reset()
        elseif key=="f" then rate=rate%#rates+1
        elseif key=="p" and state=="run" then paused=not paused
        elseif state=="won" then
            if click or key=="space" or key=="enter" then
                if stage==13 then return best end
                stage=stage+1 reset()
            end
        elseif state=="lost" then
            if click or key=="space" or key=="enter" then state="aim" paused=false sx,sy,dx,dy,seen=1,1,1,0,{} end
        elseif state=="run" then if key=="tick" and not paused then step() end
        elseif key=="space" then state="run"
        elseif click then steer(math.floor((x-left)/2)+1,y-top+1,key=="alt")
        elseif key=="enter" or key=="numPadEnter" or key=="backspace" then steer(cx,cy,key=="backspace")
        elseif key=="left" then cx=math.max(1,cx-1)
        elseif key=="right" then cx=math.min(11,cx+1)
        elseif key=="up" then cy=math.max(1,cy-1)
        elseif key=="down" then cy=math.min(8,cy+1) end
    end
end)
