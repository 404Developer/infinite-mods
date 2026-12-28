local function make(env,base)
    local pkg={path="?.lua;?/init.lua;/rom/modules/main/?.lua;/rom/modules/main/?/init.lua",
        loaded={},preload={},config="/\n;\n?\n!\n-\n",loaders={}}
    for _,name in ipairs({"_G","bit32","coroutine","math","string","table","utf8"}) do
        pkg.loaded[name]=env[name]
    end
    pkg.loaded.package=pkg
    local function patternPath(spec,name)
        local filename=spec:gsub("%?",function() return name end)
        return fs.combine(filename:sub(1,1)=="/" and "" or base or "",filename)
    end
    function pkg.searchpath(name,paths,sep,rep)
        local key=name:gsub(sep and sep:gsub("(%W)","%%%1") or "%.",function() return rep or "/" end)
        local tried={}
        for spec in paths:gmatch("[^;]+") do
            local path=patternPath(spec,key)
            if fs.exists(path) and not fs.isDir(path) then return path end
            tried[#tried+1]="\n  no file '/"..path.."'"
        end
        return nil,table.concat(tried)
    end
    pkg.loaders[1]=function(name)
        return pkg.preload[name] or ("\n  no field package.preload['"..name.."']")
    end
    pkg.loaders[2]=function(name)
        local path,err=pkg.searchpath(name,pkg.path)
        if not path then return err end
        local loader,problem=loadfile(path,"t",env)
        if not loader then return "\n  "..problem end
        return loader,path
    end
    pkg.searchers=pkg.loaders
    local loading={}
    local function import(name)
        if type(name)~="string" then error("bad argument #1 (string expected, got "..type(name)..")",2) end
        if pkg.loaded[name]~=nil then return pkg.loaded[name] end
        if loading[name] then error("loop or previous error loading module '"..name.."'",0) end
        local errors={}
        for _,find in ipairs(pkg.loaders) do
            local loader,path=find(name)
            if type(loader)=="function" then
                loading[name]=true
                local ok,value
                if path~=nil then ok,value=pcall(loader,name,path)
                else ok,value=pcall(loader,name) end
                loading[name]=nil
                if not ok then error(value,0) end
                if value~=nil then pkg.loaded[name]=value
                elseif pkg.loaded[name]==nil then pkg.loaded[name]=true end
                return pkg.loaded[name]
            elseif type(loader)=="string" then errors[#errors+1]=loader end
        end
        error("module '"..name.."' not found:"..table.concat(errors),2)
    end
    return import,pkg
end
return {make=make}
