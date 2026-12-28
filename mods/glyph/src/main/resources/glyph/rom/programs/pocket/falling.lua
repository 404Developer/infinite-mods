-- Fit fragments of stained glass into a narrow frame. A filled band turns to light.
local A=require("glyph.arcade")
local c=colors
local classic=(...)=="classic"
local moves={a="left",d="right",w="up",s="down"}
local pieces={
    {c.cyan,"##",".#"}, {c.orange,"###",".#."}, {c.pink,"##.",".#.",".##"},
    {c.lime,"#","#","#"}, {c.purple,".#.","###",".#."}, {c.blue,"##","##"},
    {c.yellow,"#.","#.","##"}, {c.red,".##","##."}, {c.lightBlue,"#.#","###"}
}
local function shard(index)
    local shape=pieces[index]
    local blocks={}
    for y=2,#shape do
        for x=1,#shape[y] do
            if shape[y]:sub(x,x)=="#" then blocks[#blocks+1]={x-1,y-2} end
        end
    end
    return blocks
end
local function rotate(blocks)
    local maxY=0
    for _,p in ipairs(blocks) do maxY=math.max(maxY,p[2]) end
    local out={}
    for _,p in ipairs(blocks) do out[#out+1]={maxY-p[2],p[1]} end
    return out
end
A.play("falling","Glassfall",function(wait,best,fit)
    if not fit(26,14) then return 0 end
    local pace=classic and A.chooseSpeed("Glassfall",9,wait)
    if classic and not pace then return end
    local _,h=term.getSize()
    fit(26,h)
    local width,height=8,h-3
    local board,active,blocks,upcoming,x,y,points,bands,gameOver,paused,bag
    local function fits(cells,left,top)
        for _,p in ipairs(cells) do
            local u,v=left+p[1],top+p[2]
            if u<1 or u>width or v<1 or v>height or board[v][u] then return false end
        end
        return true
    end
    local function take()
        if #bag==0 then for i=1,#pieces do bag[i]=i end end
        return table.remove(bag,math.random(#bag))
    end
    local function spawn()
        active,upcoming=upcoming,take()
        x,y,blocks=4,1,shard(active)
        gameOver=not fits(blocks,x,y)
    end
    local function reset()
        board,bag,points,bands,paused={},{},0,0,false
        for row=1,height do board[row]={} end
        upcoming=take()
        spawn()
    end
    local function land()
        for _,p in ipairs(blocks) do board[y+p[2]][x+p[1]]=pieces[active][1] end
        local removed=0
        for j=1,height do
            local full=true
            for i=1,width do if not board[j][i] then full=false break end end
            if full then
                A.fill(2,j+1,width*2,1,c.white)
                sleep(.08)
                table.remove(board,j)
                table.insert(board,1,{})
                removed=removed+1
            end
        end
        points=points+5+100*removed*removed
        best=math.max(best,points)
        bands=bands+removed
        spawn()
    end
    local function bottom()
        local r=y
        while fits(blocks,x,r+1) do r=r+1 end
        return r
    end
    local function level() return pace+math.floor(bands/10) end
    local function draw()
        A.fill(1,1,18,height+2,c.gray)
        A.at(2,1,"GLASSFALL",c.cyan,c.gray)
        for j=1,height do
            for i=1,width do
                local tile=board[j][i]
                A.at(i*2,j+1,tile and "[]" or " .",tile and c.black or c.gray,tile or c.black)
            end
        end
        if not gameOver then
            local r=bottom()
            for _,p in ipairs(blocks) do A.at(2*(x+p[1]),r+p[2]+1,"::",c.gray) end
            for _,p in ipairs(blocks) do A.at(2*(x+p[1]),y+p[2]+1,"<>",c.black,pieces[active][1]) end
        end
        A.fill(19,1,8,h,c.black)
        A.at(20,1,"NEXT",c.cyan)
        for _,p in ipairs(shard(upcoming)) do A.at(20+p[1]*2,2+p[2],"  ",c.black,pieces[upcoming][1]) end
        A.at(20,6,"SCORE",c.yellow) A.at(20,7,points)
        A.at(20,9,"BEST",c.yellow) A.at(20,10,best)
        A.at(20,12,"BANDS",c.cyan) A.at(20,13,bands)
        if classic then
            A.at(13,1,"L"..level(),c.yellow,c.gray)
            A.at(1,h,"Down drop  Space pause  Q",c.lightGray)
        else
            A.at(1,h,"Up spin  Space drop  Q end",c.lightGray)
        end
        if paused then A.banner("Paused",classic and "Space to resume" or "P to resume",26,h) end
        if gameOver then A.banner("Frame full","R retry   Q quit",26,h) end
    end
    reset()
    while true do
        draw()
        local delay
        if not gameOver and not paused then
            delay=classic and math.max(.08,1.1-.1*level()) or math.max(.09,.67-bands*.035)
        end
        local key,mx,my=wait(delay)
        key=moves[key] or key
        if key=="tap" then
            if mx>=19 then key="drop"
            elseif my<=4 then key="up"
            elseif mx<x*2 then key="left"
            elseif mx>x*2+3 then key="right" else key="down" end
        elseif key=="space" then key=classic and "p" or "drop"
        elseif classic and key=="down" then key="drop" end
        if key=="q" or key=="escape" then return points,best
        elseif gameOver then
            if key=="r" then reset()
            elseif classic and (key=="p" or key=="enter" or key=="numPadEnter") then
                pace=A.chooseSpeed("Glassfall",9,wait,math.min(9,level()))
                if not pace then return points,best end
                reset()
            end
        elseif key=="p" then paused=not paused
        elseif not paused then
            if key=="left" or key=="right" then
                local step=key=="left" and -1 or 1
                if fits(blocks,x+step,y) then x=x+step end
            elseif key=="up" then
                local turned=rotate(blocks)
                for _,dx in ipairs({0,-1,1,-2,2}) do
                    if fits(turned,x+dx,y) then blocks,x=turned,x+dx break end
                end
            elseif key=="drop" then
                local endY=bottom()
                points=points+endY-y y=endY land()
            elseif key=="tick" or key=="down" then
                if fits(blocks,x,y+1) then y=y+1 else land() end
            end
        end
    end
end)
