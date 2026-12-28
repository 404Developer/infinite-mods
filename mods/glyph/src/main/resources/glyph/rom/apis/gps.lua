-- A radio fix is the point at the measured distance from every responding beacon.
local locateLocal=...
local checkArg=dofile("rom/modules/main/cc/expect.lua").expect
local gps={CHANNEL_GPS=65534}
local function wirelessPort()
    for _,side in ipairs(peripheral.getNames()) do
        if peripheral.getType(side)=="modem" then
            local modem=peripheral.wrap(side)
            if modem and modem.isWireless() then return modem,side end
        end
    end
end
function gps.locateLocal()
    if type(locateLocal)=="function" then return locateLocal() end
    if commands then return commands.getBlockPosition() end
    local modem=wirelessPort()
    if modem and modem.getPosition then return modem.getPosition() end
end
local function beaconSession(modem,side,action)
    local channel=gps.CHANNEL_GPS
    local already=modem.isOpen(channel)
    if not already then modem.open(channel) end
    local reply=table.pack(pcall(action,side,channel))
    if not already then pcall(modem.close,channel) end
    if not reply[1] then error(reply[2],0) end
    return table.unpack(reply,2,reply.n)
end
local function coordinates(x,y,z)
    x,y,z=tonumber(x),tonumber(y),tonumber(z)
    if x and y and z and math.abs(x)<1e9 and math.abs(y)<1e9 and math.abs(z)<1e9 then
        return vector.new(x,y,z)
    end
end
local function solveFix(samples)
    local a=samples[1]
    if a.range==0 then return a.p end
    if #samples<3 then return end
    local b=samples[2]
    local axis=b.p-a.p
    local separation=axis:length()
    axis=axis/separation
    local function difference(sample)
        return (a.range-sample.range)*(a.range+sample.range)
    end
    local x=(difference(b)+separation^2)/(2*separation)
    for i=3,#samples do
        local c=samples[i]
        local v=c.p-a.p
        local proj=axis:dot(v)
        local normal=v-axis*proj
        local len=normal:length()
        if len>.0001 then
            local y=(difference(c)+v:dot(v)-2*proj*x)/(2*len)
            local plane=axis*x+normal*(y/len)
            local base=a.p+plane
            local up=axis:cross(normal)/len
            local function fits(t)
                for _,s in ipairs(samples) do
                    if math.abs((t-s.p):length()-s.range)>.02 then return false end
                end
                return true
            end
            -- At long range, opposite sides of the plane can have almost
            -- identical ranges. A fourth beacon gives the signed height
            -- directly. Prefer the one furthest from the first three's plane.
            local best,height=0
            for j=3,#samples do
                local sample=samples[j]
                local delta=sample.p-a.p
                local rise=up:dot(delta)
                if math.abs(rise)>math.max(.0001,best) then
                    best=math.abs(rise)
                    height=(difference(sample)+delta:dot(delta)-2*plane:dot(delta))/(2*rise)
                end
            end
            if height then
                local fix=base+up*height
                if fits(fix) then return fix end
            else
                -- A planar array cannot tell which side of its plane we are on.
                -- Report both possible locations on timeout, never a guessed fix.
                local riseSquared=a.range^2-x^2-y^2
                if math.abs(riseSquared)<.00001 and fits(base) then return base end
                if riseSquared>0 then
                    local offset=up*math.sqrt(riseSquared)
                    local front,back=base+offset,base-offset
                    if fits(front) and fits(back) then return nil,front:round(.01),back:round(.01) end
                end
            end
            return
        end
    end
end
function gps.locate(timeout,debug)
    if timeout~=nil then checkArg(1,timeout,"number") end
    if debug~=nil then checkArg(2,debug,"boolean") end
    if commands then return commands.getBlockPosition() end
    local modem,side=wirelessPort()
    if not modem then
        if debug then print("No wireless modem attached") print("Attach a Radio") end
        return nil
    end
    if debug then print("Finding position...") end
    return beaconSession(modem,side,function(side,channel)
        modem.transmit(channel,channel,"PING")
        local limit=os.startTimer(timeout or 2)
        local samples={}
        local front,back
        while true do
            local event,src,ch,reply,payload,distance=os.pullEvent()
            if event=="timer" and src==limit then
                if debug then
                    if front and back then
                        print("Ambiguous position")
                        print("Could be "..tostring(front).." or "..tostring(back))
                    else
                        print("Could not determine position")
                    end
                end
                return nil
            end
            -- Other services may share this Radio. A fix is a three-coordinate
            -- reply on the GPS channel, with a measured distance in this world.
            if event=="modem_message" and side==src and ch==channel and reply==channel
                and distance and type(payload)=="table" and #payload==3 then
                local p=coordinates(payload[1],payload[2],payload[3])
                if p then
                    if debug then print(distance.." metres from "..tostring(p)) end
                    local found=false
                    for _,sample in ipairs(samples) do
                        if (sample.p-p):length()<.001 then sample.range=distance found=true break end
                    end
                    if not found and #samples<16 then samples[#samples+1]={p=p,range=distance} end
                    local point
                    if distance==0 then point=p else point,front,back=solveFix(samples) end
                    if point then
                        point=point:round(.01)
                        os.cancelTimer(limit)
                        if debug then print("Position is "..tostring(point)) end
                        return point.x,point.y,point.z
                    end
                end
            end
        end
    end)
end
function gps.host(x,y,z)
    local modem,side=wirelessPort()
    if not modem then error("No wireless modems found. Attach a Radio",0) end
    if not x then x,y,z=modem.getPosition() end
    local p=assert(coordinates(x,y,z),"Use gps host [x y z]")
    beaconSession(modem,side,function(side,channel)
        print("GPS host on "..side)
        print("Position is "..tostring(p))
        local served=0
        while true do
            local _,src,ch,reply,body,distance=os.pullEvent("modem_message")
            if side==src and ch==channel and body=="PING" and distance then
                modem.transmit(reply,channel,{p.x,p.y,p.z})
                served=served+1
                local _,line=term.getCursorPos()
                term.setCursorPos(1,line)
                term.clearLine()
                local status=served..(served==1 and " GPS request served" or " GPS requests served")
                term.write(status:sub(1,(term.getSize())))
            end
        end
    end)
end
for name,operation in pairs(gps) do _ENV[name]=operation end
return gps
