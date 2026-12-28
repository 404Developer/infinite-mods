local values,defs={},{}
local compile=load
local settings={}
local expect=dofile("rom/modules/main/cc/expect.lua")
local checkArg=expect.expect
local systemModule=...
if type(systemModule)~="function" then
    systemModule=function(name)
        local env=setmetatable({},{__index=_G})
        env.require,env.package=dofile("rom/modules/main/cc/require.lua").make(env,"")
        env.package.path="/rom/modules/main/?.lua;/rom/modules/main/?/init.lua"
        return env.require(name)
    end
end
local settingTypes={number=true,string=true,boolean=true,["table"]=true}
local function copySetting(value,seen)
    if value==nil then return nil end
    if not settingTypes[type(value)] then error("Cannot serialize type "..type(value),0) end
    if type(value)~="table" then return value end
    seen=seen or {}
    if seen[value] then error("Cannot serialize table with recursive entries",0) end
    if seen[value]==false then error("Cannot serialize table with repeated entries",0) end
    seen[value]=true
    local out={}
    for key,item in next,value do out[copySetting(key,seen)]=copySetting(item,seen) end
    seen[value]=false
    return out
end
function settings.define(k,options)
    checkArg(1,k,"string")
    checkArg(2,options,"table","nil")
    options=options or {}
    local description=expect.field(options,"description","string","nil")
    local fallback=copySetting(expect.field(options,"default","number","string","boolean","table","nil"))
    local kind=expect.field(options,"type","string","nil")
    if kind and not settingTypes[kind] then
        error(('Unknown type %q. Expected one of number, string, boolean, table.'):format(kind),2)
    end
    defs[k]={description=description,default=fallback,type=kind}
end
function settings.getDetails(k)
    checkArg(1,k,"string")
    local def=defs[k] or {}
    local fallback=copySetting(def.default)
    -- Both fields share the copy when there is no override. An explicit table
    -- value stays live here. Use get for a separate copy of the current value.
    local value=values[k]
    local changed=value~=nil
    if not changed then value=fallback end
    return {description=def.description,type=def.type,default=fallback,value=value,changed=changed}
end
function settings.undefine(k) defs[checkArg(1,k,"string")]=nil end
function settings.get(k,default)
    checkArg(1,k,"string")
    if values[k]~=nil then return copySetting(values[k]) end
    if default~=nil then return default end
    return copySetting(defs[k] and defs[k].default)
end
local function settingChange(k,value)
    -- Report the new override, including nil on reset. The previous value
    -- includes the default. queueEvent makes a snapshot of table arguments.
    local old=values[k]
    if old==nil and defs[k] then old=defs[k].default end
    values[k]=value
    if old~=value then os.queueEvent("setting_changed",k,value,old) end
end
function settings.set(k,v)
    checkArg(1,k,"string")
    checkArg(2,v,"number","string","boolean","table")
    if defs[k] and defs[k].type then checkArg(2,v,defs[k].type) end
    settingChange(k,copySetting(v))
end
function settings.unset(k) settingChange(checkArg(1,k,"string"),nil) end
function settings.clear() for k in pairs(values) do settings.unset(k) end end
function settings.getNames()
    local t={}
    for k in pairs(values) do t[#t+1]=k end
    for k in pairs(defs) do if values[k]==nil then t[#t+1]=k end end
    table.sort(t) return t
end
function settings.save(path)
    if path~=nil then checkArg(1,path,"string") end
    local text=textutils.serialize(values)
    path=path or ".settings"
    -- Preserve the old settings file on a full disk. An existing file can
    -- be replaced in one transaction without first opening it for truncation.
    if fs.exists(path) and fs.writeFile then
        local ok=pcall(fs.writeFile,path,text)
        return ok
    end
    local file=fs.open(path,"w")
    if not file then return false end
    local ok=pcall(function() file.write(text) file.close() end)
    return ok
end

-- Recover literal entries from older settings that also contain values we cannot
-- store. Compile only for syntax validation. Never run a settings file as code.
local function settingsFields(text)
    local body=text:match("^%s*{(.*)}%s*$")
    if not body or not compile("return "..text,"@.settings","t",{}) then return end
    local lex=systemModule("cc.internal.syntax.lexer").lex_one
    local begin={["{"]=true,["("]=true,["["]=true,["function"]=true,["do"]=true,["if"]=true,["repeat"]=true}
    local finish={["}"]=true,[")"]=true,["]"]=true,["end"]=true,["until"]=true}
    local values,pos,start,depth={},1,1,0
    local silent={report=function() end}
    body=body..","
    while pos<=#body do
        local _,first,last=lex(silent,body,pos)
        if not last or last<pos then return end
        local token=body:sub(first,last)
        if begin[token] then depth=depth+1
        elseif finish[token] then depth=depth-1
        elseif depth==0 and (token=="," or token==";") then
            local entry=textutils.unserialize("{"..body:sub(start,first-1).."}")
            if entry then for key,value in pairs(entry) do values[key]=value end end
            start=last+1
        end
        pos=last+1
    end
    return values
end
function settings.load(path)
    if path~=nil then checkArg(1,path,"string") end
    local f=fs.open(path or ".settings","r") if not f then return false end
    local text=f.readAll() f.close()
    local v=textutils.unserialize(text) or settingsFields(text)
    if type(v)~="table" then return false end
    for k,item in pairs(v) do if type(k)=="string" then pcall(settings.set,k,item) end end
    return true
end
for key,value in pairs(settings) do _ENV[key]=value end
return settings
