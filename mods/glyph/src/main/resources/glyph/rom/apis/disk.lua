-- Two devices can have the same media type. Resolve by name each time so
-- a new Disk or a reconnected Dock is visible to existing programs.
local api={}
local function drive(name)
    if type(name)~="string" then error("bad argument #1 (string expected, got "..type(name)..")",3) end
    return peripheral.getType(name)=="drive"
end

local queries={isPresent="isDiskPresent",hasData="hasData",hasAudio="hasAudio",
    getID="getDiskID",getLabel="getDiskLabel",getMountPath="getMountPath",getAudioTitle="getAudioTitle"}
for key,method in pairs(queries) do
    api[key]=function(name)
        if drive(name) then return peripheral.call(name,method) end
        if key=="isPresent" or key=="hasData" or key=="hasAudio" then return false end
        return nil
    end
end

function api.setLabel(name,label)
    if drive(name) then peripheral.call(name,"setDiskLabel",label) end
end
function api.eject(name)
    if drive(name) then peripheral.call(name,"ejectDisk") end
end
function api.playAudio(name)
    if drive(name) then peripheral.call(name,"playAudio") end
end
function api.stopAudio(name)
    if not name then
        for _,side in ipairs(peripheral.getNames()) do api.stopAudio(side) end
    elseif drive(name) then peripheral.call(name,"stopAudio") end
end

for k,f in pairs(api) do _ENV[k]=f end
return api
