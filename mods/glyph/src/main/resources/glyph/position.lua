do
    local start=assert(loadfile("rom/apis/gps.lua","t",setmetatable({},{__index=_G})))
    gps=start(function() return numeric(rpc("locate")) end)
end
