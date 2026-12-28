local api=require("cc.completion")
local result={}
function result.help(sh,part) return help.completeTopic(part) end
local function paths(sh,part,files,dirs)
    return fs.complete(part,sh.dir(),{
        include_files=files,include_dirs=dirs,include_hidden=settings.get("shell.autocomplete_hidden")
    })
end
function result.file(sh,part) return paths(sh,part,true,false) end
function result.dir(sh,part) return paths(sh,part,false,true) end
function result.dirOrFile(sh,part,prev,space)
    local list=paths(sh,part,true,true)
    if space then
        for i,s in ipairs(list) do if s:sub(-1)~="/" then list[i]=s.." " end end
    end
    return list
end
for name,fn in pairs(api) do
    result[name]=function(sh,part,prev,...) return fn(part,...) end
end
function result.program(sh,part) return sh.completeProgram(part) end
function result.programWithArgs(sh,part,prev,start)
    start=start or 2
    if #prev<start then
        local results=result.program(sh,part)
        local rules=sh.getCompletionInfo()
        for i,suffix in ipairs(results) do
            if suffix:sub(-1)~="/" and rules[sh.resolveProgram(part..suffix)] then results[i]=suffix.." " end
        end
        return results
    end
    local path=sh.resolveProgram(prev[start])
    local spec=path and sh.getCompletionInfo()[path]
    if spec then
        return spec.fnComplete(sh,#prev-start+1,part,{table.unpack(prev,start)})
    end
end
function result.build(...)
    local specs=table.pack(...)
    return function(sh,index,text,prev)
        local spec=specs[index]
        if index>specs.n and type(specs[specs.n])=="table" and specs[specs.n].many then
            spec=specs[specs.n]
        end
        if type(spec)=="function" then return spec(sh,text,prev) end
        if type(spec)=="table" then return spec[1](sh,text,prev,table.unpack(spec,2)) end
    end
end
return result
