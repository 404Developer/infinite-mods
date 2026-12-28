-- Resolve the complete selection before editing either volume. Shell diagnostics
-- are printed here, while fs.copy/move still raise errors for Lua callers.
local function resolve(verb,args,n)
    local paths,seen={},{}
    for i=1,n do
        local pattern=shell.resolve(args[i])
        local glob=pattern:find("[*?]")
        local matches
        if glob then matches=fs.find(pattern)
        elseif fs.exists(pattern) then matches={pattern}
        else matches={} end
        if #matches==0 then
            printError((verb=="delete" and args[i]..": " or "").."No matching files")
            return
        end
        for _,source in ipairs(matches) do
            if fs.isDriveRoot(source) then
                if not glob then
                    if verb=="rename" then printError("Can't rename mounts")
                    else printError("Cannot "..verb.." mount /"..source) end
                    if verb=="delete" then print("To delete its contents run "..arg[0].." /"..(source=="" and "" or source.."/").."*") end
                    return
                end
            elseif not seen[source] then
                if verb~="copy" and fs.isReadOnly(source) then
                    if verb=="rename" then printError("Source is read-only")
                    else printError("Cannot "..verb.." read-only file /"..source) end
                    return
                end
                paths[#paths+1]=source
                seen[source]=true
            end
        end
    end
    return paths
end
local function act(verb,args)
    local deleting=verb=="delete"
    local n=#args-(deleting and 0 or 1)
    if n<1 or args[#args]=="" then
        print("Usage: "..arg[0]..(deleting and " <paths>" or " <source> <destination>"))
        return
    end
    if deleting then
        for i=1,n do
            for _,path in ipairs(resolve(verb,{args[i]},1) or {}) do
                local ok,why=pcall(fs.delete,path)
                if not ok then printError(why) end
            end
        end
        return
    end
    local paths=resolve(verb,args,n)
    if not paths then return end
    local dest=shell.resolve(args[#args])
    local folder=fs.isDir(dest) and verb~="rename"
    if #paths>1 and not folder then printError("Cannot overwrite file multiple times") return end
    local plan,taken={},{}
    for _,source in ipairs(paths) do
        local target=folder and fs.combine(dest,fs.getName(source)) or dest
        if fs.isReadOnly(target) then printError("Destination is read-only") return end
        if taken[target] or fs.exists(target) then printError("Destination exists") return end
        taken[target]=true
        plan[#plan+1]={source,target}
    end
    local apply=verb=="copy" and fs.copy or fs.move
    for _,entry in ipairs(plan) do apply(entry[1],entry[2]) end
end
return function(verb,...)
    local ok,why=pcall(act,verb,{...})
    if not ok then printError(why) end
end
