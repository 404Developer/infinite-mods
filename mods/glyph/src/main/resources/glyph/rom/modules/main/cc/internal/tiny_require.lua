-- A ROM-only loader. This also works before the calling environment has a package table.
local cache={}
local function import(name)
    assert(type(name)=="string" and name:match("^[%w_.]+$") and not name:find("..",1,true),"Invalid module")
    if cache[name]~=nil then return cache[name] end
    local path="rom/modules/main/"..name:gsub("%.","/")
    if not fs.exists(path..".lua") then path=path.."/init" end
    local fn=assert(loadfile(path..".lua","t",setmetatable({require=import},{__index=_G})))
    cache[name]=true
    local ok,value=pcall(fn,name,path..".lua")
    if not ok then cache[name]=nil error(value,2) end
    if value~=nil then cache[name]=value end
    return cache[name]
end
return import
