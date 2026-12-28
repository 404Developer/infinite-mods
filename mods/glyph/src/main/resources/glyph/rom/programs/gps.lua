local action,x,y,z=...
if action=="host" then
    if pocket then print("GPS Hosts must be stationary") return end
    if not x or tonumber(x) and tonumber(y) and tonumber(z) then
        local ok,why=pcall(gps.host,x,y,z)
        if not ok then printError(why) end
        return
    end
elseif action=="locate" then
    local a,b,c=gps.locate(tonumber(x) or 2,true)
    if commands and a and b and c then print(a,b,c) end
    return
elseif not action or action=="local" then
    local a,b,c=gps.locateLocal()
    if a then print(a,b,c) return end
    if action then printError("Attach a Radio") return end
end
print("Usages:")
print("gps host")
print("gps host <x> <y> <z>")
print("gps locate")
