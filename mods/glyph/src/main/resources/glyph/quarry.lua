local function topUp(limit)
    return systemModule("glyph.fuel")(limit)
end
local function travelFuel()
    local fuel=turtle.getFuelLevel()
    return fuel=="unlimited" and math.huge or fuel
end

-- Wide rows include the starting position. Only the return route reserves
-- fuel for the journey back. The one-way route can run on a one-move tank.
local function tunnel(length,profile)
    local returning=profile=="return"
    local mined=0
    local function collected()
        mined=mined+1
        if mined%25==0 then print("Mined "..mined.." items.") end
    end
    local function clear(check,dig)
        while check() do
            local ok,why=dig()
            if not ok then error(why or "Cannot clear passage",0) end
            collected()
        end
    end
    local function fuel(reserve)
        local waiting=false
        while travelFuel()<reserve do
            if turtle.getFuelLimit()<reserve then error("Fuel limit too low for the return trip",0) end
            if not topUp(1) then
                if not waiting then print("Add fuel to cargo to continue.") waiting=true end
                os.pullEvent("turtle_inventory")
            end
        end
        if waiting then print("Resuming Tunnel.") end
    end
    if profile=="narrow" then
        for i=1,length do
            fuel(1)
            clear(turtle.detect,turtle.dig)
            assert(turtle.forward())
            clear(turtle.detectUp,turtle.digUp)
        end
        print(length,"narrow steps cleared")
        return true
    end
    local depth,raised,facing=0,false,0
    local function rotate(to)
        if (to-facing)%4==3 then assert(turtle.turnLeft()) facing=to end
        while facing~=to do assert(turtle.turnRight()) facing=(facing+1)%4 end
    end
    local function step(move,detect,dig,attack)
        while true do
            fuel(1)
            clear(detect,dig)
            local ok,reason=move()
            if ok then return end
            if returning or reason~="Movement obstructed" then error(reason or "Cannot move",0) end
            -- A loose block may have fallen into the opening during the move.
            if not detect() then
                if attack() then collected() else sleep(.5) end
            end
        end
    end
    print("Tunnelling...")
    local ok,why=pcall(function()
        for row=1,length do
            if returning then fuel(row==1 and 2 or row+2) end
            if row>1 then
                step(turtle.forward,turtle.detect,turtle.dig,turtle.attack)
                depth=depth+1
            end
            if not returning and not turtle.detectDown() and turtle.getItemCount()>0 then
                turtle.placeDown()
            end
            clear(turtle.detectUp,turtle.digUp)
            rotate(3)
            clear(turtle.detect,turtle.dig)
            step(turtle.up,turtle.detectUp,turtle.digUp,turtle.attackUp)
            raised=true
            clear(turtle.detect,turtle.dig)
            rotate(1)
            clear(turtle.detect,turtle.dig)
            step(turtle.down,turtle.detectDown,turtle.digDown,turtle.attackDown)
            raised=false
            clear(turtle.detect,turtle.dig)
            rotate(0)
        end
    end)
    if not ok and why=="Terminated" then error(why,0) end
    rotate(0)
    if raised then assert(turtle.down(),"Return path blocked below") end
    if returning then
        for i=1,depth do assert(turtle.back(),"Return path blocked behind") end
    end
    if ok then
        if depth==0 or returning then print("Home. Tunnel rows",length) end
        print("Tunnel complete.")
    else
        printError("Aborting Tunnel. "..tostring(why))
    end
    print("Mined "..mined.." items total.")
    return ok
end

local function excavate(side,depth)
    local x,z,d,facing=0,0,0,0
    local function turn(to)
        if (to-facing)%4==3 then assert(turtle.turnLeft()) facing=to end
        while facing~=to do assert(turtle.turnRight()) facing=(facing+1)%4 end
    end
    local function fuel(need)
        while travelFuel()<need do
            if not topUp(1) then return false end
        end
        return true
    end
    local function forward()
        local ok,why=turtle.forward()
        if not ok then return false,why end
        if facing==0 then z=z+1 elseif facing==2 then z=z-1
        elseif facing==1 then x=x+1 else x=x-1 end
        return true
    end
    local function retrace(move,dig,attack)
        while true do
            local ok,reason=move()
            if ok then return end
            if reason~="Movement obstructed" then error(reason,0) end
            if not dig() and not attack() then sleep(.5) end
        end
    end
    local function cross() retrace(forward,turtle.dig,turtle.attack) end
    -- Without a depth, cut the surface first. Each new layer starts under
    -- the last corner of the previous layer, with no empty trip between cuts.
    local function openPit()
        local delivered,nextReport=0,50
        local function tally()
            local _,free,cargo=numeric(rpc("rover","survey"))
            if delivered+cargo>=nextReport then
                print("Mined "..(delivered+cargo).." items.")
                nextReport=(math.floor((delivered+cargo)/50)+1)*50
            end
            return free
        end
        local function deliver(keepFuel)
            print("Unloading items...")
            turn(2)
            for i=1,16 do
                local left=turtle.getItemCount(i)
                if left>0 and keepFuel and turtle.getFuelValue(i)>0 then
                    keepFuel=false
                elseif left>0 then
                    turtle.select(i)
                    while left>0 and turtle.drop() do
                        local after=turtle.getItemCount(i)
                        if after>=left then break end
                        delivered=delivered+left-after
                        left=after
                    end
                end
            end
            turtle.select(1)
            turn(0)
        end
        -- On a partially cut surface, every earlier column and the route
        -- along the first column remain open. Retrace the same path when resuming.
        local function homeward()
            print("Returning to surface...")
            while d>0 do retrace(turtle.up,turtle.digUp,turtle.attackUp) d=d-1 end
            if x>0 then turn(3) while x>0 do cross() end end
            if z>0 then turn(2) while z>0 do cross() end end
        end
        local function resupply()
            local ax,az,ad,heading=x,z,d,facing
            local cost=ax+az+ad
            homeward()
            local need=cost*2+2
            local cap=turtle.getFuelLimit()
            if cap~="unlimited" and need>cap then return false,"Fuel limit too low to resume" end
            local ready=fuel(need)
            deliver(true)
            if not ready then
                print("Waiting for fuel")
                while not fuel(need) do os.pullEvent("turtle_inventory") end
            end
            if tally()==0 then return false,"No space to unload at the start" end
            print("Resuming mining...")
            while z<az do cross() end
            if ax>0 then turn(1) while x<ax do cross() end end
            while d<ad do retrace(turtle.down,turtle.digDown,turtle.attackDown) d=d+1 end
            turn(heading)
            return true
        end
        local function advance(heading)
            local down=heading==nil
            if not down then turn(heading) end
            local dig=down and turtle.digDown or turtle.dig
            local detect=down and turtle.detectDown or turtle.detect
            local attack=down and turtle.attackDown or turtle.attack
            local move=down and turtle.down or forward
            while true do
                local full=tally()==0
                if full or not fuel(x+z+d+2) then
                    print(full and "No empty slots left." or "Not enough Fuel")
                    local ready,why=resupply()
                    if not ready then return false,why end
                end
                local ok,why=move()
                if ok then
                    if down then
                        d=d+1
                        if d%10==0 then print("Descended "..d.." metres.") end
                    end
                    return true
                end
                if why~="Movement obstructed" then return false,why end
                if detect() then
                    local dug,reason=dig()
                    if not dug then return false,reason end
                elseif not attack() then sleep(.5) end
            end
        end
        turtle.select(1)
        if not fuel(2) then print("Out of Fuel") return true end
        print("Excavating...")
        -- Make room before opening the first cell. Otherwise the first drop
        -- can land outside the Rover before the regular supply check runs.
        if tally()==0 then
            print("No empty slots left.")
            local ready,why=resupply()
            if not ready then printError(why) return false end
        end
        local opened=turtle.detectDown() and turtle.digDown()
        local along,across=0,1
        local function sweep()
            for row=0,side-1 do
                if row>0 then
                    local ok,why=advance(across)
                    if not ok then return false,why end
                end
                local heading=(along+2*(row%2))%4
                for step=2,side do
                    local ok,why=advance(heading)
                    if not ok then return false,why end
                end
            end
            return advance()
        end
        while true do
            local ok,why=sweep()
            if not ok then
                if why then printError(why) end
                break
            end
            along,across=(across+2)%4,(along+2*(side%2))%4
        end
        homeward()
        deliver(false)
        if opened and turtle.getItemCount(1)>0 and not turtle.detectDown() then turtle.placeDown() end
        print("Mined "..delivered.." items total.")
        return true
    end
    if not depth then return openPit() end
    local function home()
        -- The outside edges of a partially dug layer may still be solid.
        -- Retrace the open row to its entrance, then step through earlier rows.
        while x>0 do
            if x%2==1 then
                turn(0) while z<side-1 do cross() end
            else
                turn(2) while z>0 do cross() end
            end
            turn(3) cross()
        end
        turn(2)
        while z>0 do cross() end
        while d>0 do retrace(turtle.up,turtle.digUp,turtle.attackUp) d=d-1 end
        turn(0)
    end
    local function unload()
        turn(2)
        local selected=turtle.getSelectedSlot()
        for i=1,16 do
            if turtle.getItemCount(i)>0 and turtle.getFuelValue(i)==0 then turtle.select(i) turtle.drop() end
        end
        turtle.select(selected)
        turn(0)
    end
    local function collect(direction)
        local down=direction==nil
        local level,free=numeric(rpc("rover","survey"))
        local distance=d+x*side+(x%2==0 and z or side-1-z)
        if free==0 then
            local oldX,oldZ,oldD,oldFacing=x,z,d,facing
            home() unload()
            level,free=numeric(rpc("rover","survey"))
            if free==0 or not fuel(distance*2+2) then return false,"Check storage and fuel at the start" end
            while d<oldD do retrace(turtle.down,turtle.digDown,turtle.attackDown) d=d+1 end
            while x<oldX do
                if x%2==0 then
                    turn(0) while z<side-1 do cross() end
                else
                    turn(2) while z>0 do cross() end
                end
                turn(1) cross()
            end
            turn(z<oldZ and 0 or 2)
            while z~=oldZ do cross() end
            turn(oldFacing)
        end
        if level<distance+2 and not fuel(distance+2) then return false,"Refuel before continuing" end
        if down then
            if turtle.detectDown() then
                local ok,why=turtle.digDown()
                if not ok then return false,why end
            end
            local ok,why=turtle.down()
            if ok then d=d+1 end
            return ok,why
        end
        turn(direction)
        if turtle.detect() then
            local ok,why=turtle.dig()
            if not ok then return false,why end
        end
        return forward()
    end
    local function layer()
        local ok,why=collect()
        if not ok then return false,why end
        for row=0,side-1 do
            if row>0 then
                ok,why=collect(1)
                if not ok then return false,why end
            end
            for col=2,side do
                ok,why=collect(row%2==0 and 0 or 2)
                if not ok then return false,why end
            end
        end
        -- Return along the open edges to start the next layer directly below.
        turn(2)
        while z>0 do cross() end
        turn(3)
        while x>0 do cross() end
        turn(0)
        return true
    end
    local complete=0
    while complete<depth do
        local ok,why=layer()
        if not ok then printError(why or "Digging stopped") break end
        complete=complete+1
        print("Layer",complete)
    end
    home()
    if complete>0 then unload() end
    print("Home. Layers cleared",complete)
    return true
end

local function dance(beats)
    if beats then
        for i=1,beats do
            assert((i%4<2 and turtle.turnLeft or turtle.turnRight)())
            sleep(.35)
        end
        return true
    end

    -- Give the key and Stop events a turn between timed Rover operations,
    -- including when a move is blocked and finishes without an animation.
    local function beat(move)
        local moved=move()
        sleep(.1)
        return moved
    end
    local function spin(turn)
        for n=1,4 do if not beat(turn) then return end end
    end
    local function square(turn,undo)
        for edge=1,4 do
            if not beat(turtle.back) then
                -- Stay within the dance floor even when one side is blocked.
                for step=2,edge do
                    if not beat(undo) or not beat(turtle.forward) then return false end
                end
                return true
            end
            if not beat(turn) then return false end
        end
        return true
    end
    -- Step to one side and retrace only the distance we actually travelled.
    -- A short dance floor should never cause drift from one verse to the next.
    local function sidestep(turn,other)
        if not beat(turn) then return false end
        local distance=0
        while distance<2 and beat(turtle.back) do distance=distance+1 end
        if not beat(other) or not beat(other) then return false end
        for step=1,distance do if not beat(turtle.back) then return false end end
        return beat(turn)
    end
    local function steps()
        while true do
            local move=math.random(1,9)
            local left=move%2==0
            local turn=left and turtle.turnLeft or turtle.turnRight
            local other=left and turtle.turnRight or turtle.turnLeft
            if move>=6 and travelFuel()>=4 then
                local routine=move<=7 and sidestep or square
                if not routine(turn,other) then return false end
            elseif move<=3 and travelFuel()>=2 and beat(turtle.up) then
                if move~=1 then spin(turn) end
                if not beat(turtle.down) then return false end
            else
                spin(turn)
            end
        end
    end
    local token,external
    local function perform()
        for _,side in ipairs(peripheral.getNames()) do
            if disk.hasAudio(side) then
                local title=disk.getAudioTitle(side)
                -- A turn can put a different drive on this side. Keep the
                -- playback handle for the actual Dock which started playing.
                local ok,id=pcall(rpc,"peripheral",side,"playAudio","dance")
                if ok and tonumber(id) then
                    token=id
                elseif not ok then
                    -- Add-on drives may only implement the public methods.
                    external={side=side,title=title}
                    disk.playAudio(side)
                end
                if token or external then print("Playing",title) break end
            end
        end
        print("Press any key to stop.")
        return parallel.waitForAny(function() os.pullEvent("key") end,steps)
    end
    local ok,result=pcall(perform)
    if token then rpc("rover","finishDance",token)
    elseif external then
        pcall(function()
            if disk.getAudioTitle(external.side)==external.title then disk.stopAudio(external.side) end
        end)
    end
    if not ok then printError(result) return false end
    if result==2 then printError("Dance floor blocked") return false end
    return true
end
