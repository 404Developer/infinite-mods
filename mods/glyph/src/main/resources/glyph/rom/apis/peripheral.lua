-- The resident API receives one directory snapshot for a scan. A separately
-- loaded copy can instead use the peripherals supplied by its environment.
local host=...
if type(host)~="table" or not host.discover then host=nil end
local native=peripheral
local sides=not host and rs.getSides()
local check=host and host.check or dofile("rom/modules/main/cc/expect.lua").expect
local api={}

local function hubFor(name)
    for _,face in ipairs(sides) do
        if native.hasType(face,"peripheral_hub") and native.call(face,"isPresentRemote",name) then
            return face
        end
    end
end

local function route(name,operation,...)
    if native.isPresent(name) then return native[operation](name,...) end
    local face=hubFor(name)
    if face then return native.call(face,operation.."Remote",name,...) end
    return nil
end

function api.getNames()
    if host then
        local _,list=host.discover()
        return list
    end
    local list={}
    for _,face in ipairs(sides) do
        if native.isPresent(face) then
            list[#list+1]=face
            if native.hasType(face,"peripheral_hub") then
                for _,name in ipairs(native.call(face,"getNamesRemote")) do list[#list+1]=name end
            end
        end
    end
    return list
end

function api.isPresent(name)
    check(1,name,"string")
    if host then return host.discover()[name]~=nil end
    return native.isPresent(name) or hubFor(name)~=nil
end

local function metadata(device,field,kind)
    local mt=getmetatable(device)
    if type(mt)=="table" and mt.__name=="peripheral" and type(mt[field])==kind then return mt[field] end
    error("bad argument #1 (table is not a peripheral)",3)
end

function api.getName(device)
    check(1,device,"table")
    local name=metadata(device,"name","string")
    return name
end

function api.getType(device)
    check(1,device,"string","table")
    if type(device)=="table" then return table.unpack(metadata(device,"types","table")) end
    if not host then return route(device,"getType") end
    local kinds=host.discover()[device]
    if not kinds then return nil end
    return table.unpack(host.split(kinds))
end

local function includes(kinds,kind)
    if not kinds then return nil end
    return (" "..kinds.." "):find(" "..kind.." ",1,true)~=nil and not kind:find(" ",1,true)
end

function api.hasType(device,kind)
    check(1,device,"string","table")
    check(2,kind,"string")
    if type(device)=="table" then return metadata(device,"types","table")[kind]~=nil end
    if not host then return route(device,"hasType",kind) end
    return includes(host.discover()[device],kind)
end

function api.getMethods(name)
    check(1,name,"string")
    if not host then return route(name,"getMethods") end
    local device=host.lookup(name)
    if not device then return nil end
    local methods={}
    for k in pairs(device) do methods[#methods+1]=k end
    table.sort(methods)
    return methods
end

function api.call(name,method,...)
    check(1,name,"string")
    check(2,method,"string")
    if not host then return route(name,"call",method,...) end
    local device=host.lookup(name)
    if not device then return nil end
    local invoke=device[method]
    if not invoke then error("No such method "..method,2) end
    return invoke(...)
end

local function wrapper(name,types)
    for _,kind in ipairs(types) do types[kind]=true end
    return setmetatable({}, {__name="peripheral",name=name,type=types[1],types=types})
end

-- The type list belongs to this wrapper. Each method acts on the current
-- peripheral at that name, so a detached device cannot be used via a saved function.
local function bind(name,kinds,methods,checked)
    local device=host.bind(name,kinds,methods,checked)
    if not device then return nil end
    local wrapped=wrapper(name,host.split(kinds))
    for key in pairs(device) do
        wrapped[key]=function(...) return api.call(name,key,...) end
    end
    return wrapped
end

function api.wrap(name)
    check(1,name,"string")
    if host then
        local kinds,_,methods,checked=host.discover()
        return bind(name,kinds[name],methods[name],checked)
    end
    local methods=api.getMethods(name)
    if not methods then return nil end
    local wrapped=wrapper(name,{api.getType(name)})
    for _,key in ipairs(methods) do
        wrapped[key]=function(...) return api.call(name,key,...) end
    end
    return wrapped
end

function api.find(kind,filter)
    check(1,kind,"string")
    if filter~=nil then check(2,filter,"function") end
    local types,list,methods,checked
    if host then types,list,methods,checked=host.discover() else list=api.getNames() end
    local results={}
    for _,name in ipairs(list) do
        local match
        if host then match=includes(types[name],kind) else match=api.hasType(name,kind) end
        if match then
            local device
            if host then device=bind(name,types[name],methods[name],checked) else device=api.wrap(name) end
            if not filter or filter(name,device) then results[#results+1]=device end
        end
    end
    return table.unpack(results)
end

for k,f in pairs(api) do _ENV[k]=f end
return api
