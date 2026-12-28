-- Search paths for the virtual ROM, local programs, and removable drives.
-- A quoted phrase is a separate argument even when it touches another word.
-- Preserve empty phrases, and let an unfinished phrase extend to the end.
local function words(line)
    local items,pos={},1
    while pos<=#line do
        local first=line:find('"',pos,true)
        for word in line:sub(pos,first and first-1 or -1):gmatch("[^ \t]+") do
            items[#items+1]=word
        end
        if not first then break end
        local last=line:find('"',first+1,true) or #line+1
        items[#items+1]=line:sub(first+1,last-1)
        pos=last+1
    end
    return items
end
local function choices(text,list)
    local out={}
    for _,item in ipairs(list) do
        if #item>#text and item:sub(1,#text)==text then out[#out+1]=item:sub(#text+1) end
    end
    table.sort(out)
    return out
end
help={}
do
    local path="/rom/help"
    function help.path() return path end
    function help.setPath(p) path=checkArg(1,p,"string") end
    function help.lookup(topic)
        checkArg(1,topic,"string")
        for root in path:gmatch("[^:]+") do
            for _,suffix in ipairs({"",".md",".txt"}) do
                local file=fs.combine(root,topic..suffix)
                if fs.exists(file) and not fs.isDir(file) then return file end
            end
        end
    end
    function help.topics()
        local result,seen={"index"},{index=true}
        for root in path:gmatch("[^:]+") do
            if fs.isDir(root) then
                for _,file in ipairs(fs.list(root)) do
                    local topic=file:gsub("%.txt$",""):gsub("%.md$","")
                    if not seen[topic] and topic:sub(1,1)~="."
                        and (root=="/rom/help" or not fs.isDir(fs.combine(root,file))) then
                        result[#result+1]=topic seen[topic]=true
                    end
                end
            end
        end
        table.sort(result) return result
    end
    function help.completeTopic(part) return choices(checkArg(1,part,"string"),help.topics()) end
end
local dir,running="","shell"
local aliases={cp="copy",rm="delete",mv="move",ls="list",dir="list",clr="clear",rs="redstone",sh="shell"}
if native.isColor() then aliases.background,aliases.foreground="bg","fg" end
local path=".:/rom/programs:/rom/programs/fun:/rom/programs/rednet:/rom/programs/http"
if turtle then path=path..":/rom/programs/turtle" end
if pocket then path=path..":/rom/programs/pocket" end
if commands then path=path..":/rom/programs/command" end
if native.isColor() then path=path..":/rom/programs/advanced:/rom/programs/fun/advanced" end
local checkShell=checkArg
shell={}
function shell.path() return path end
function shell.setPath(p) path=checkShell(1,p,"string") end
function shell.setAlias(name,target)
    checkShell(1,name,"string")
    aliases[name]=checkShell(2,target,"string")
end
function shell.clearAlias(name) aliases[checkShell(1,name,"string")]=nil end
function shell.aliases() local a={} for k,v in pairs(aliases) do a[k]=v end return a end
function shell.dir() return dir end
function shell.setDir(s)
    checkShell(1,s,"string")
    if not fs.isDir(s) then error("Not a directory",2) end
    dir=fs.combine(s)
end
function shell.resolve(s)
    checkShell(1,s,"string")
    return fs.combine(s:find("^[/\\]") and "" or dir,s)
end
function shell.getRunningProgram() return running end
local function programList(hidden,prefix)
    local programs,paths={},{}
    for root in path:gmatch("[^:]+") do
        local folder=shell.resolve(root)
        for _,file in ipairs(folderEntries(folder) or {}) do
            if file:sub(-1)~="/" then
                local name=#file>4 and file:gsub("%.lua$","") or file
                if (not prefix or #name>#prefix and name:sub(1,#prefix)==prefix)
                    and (hidden or file:sub(1,1)~=".") and not paths[name] then
                    programs[#programs+1]=name
                    paths[name]=fs.combine(folder,file)
                end
            end
        end
    end
    table.sort(programs)
    return programs,paths
end
function shell.programs(hidden)
    if hidden~=nil then checkShell(1,hidden,"boolean") end
    return (programList(hidden))
end
function shell.resolveProgram(s)
    checkShell(1,s,"string")
    local name=aliases[s] or s
    if name=="" then return end
    local function probe(p)
        if p:sub(1,4)=="rom/" and not p:find("[*?]") then
            local entries=folderEntries(fs.getDir(p))
            local leaf=fs.getName(p)
            if entries and entries[leaf] then return p end
            if entries and entries[leaf..".lua"] then return p..".lua" end
            return
        end
        if fs.exists(p) and not fs.isDir(p) then return p end
        if fs.exists(p..".lua") and not fs.isDir(p..".lua") then return p..".lua" end
    end
    if name:find("[/\\]") then return probe(shell.resolve(name)) end
    for root in path:gmatch("[^:]+") do
        local hit=probe(fs.combine(shell.resolve(root),name))
        if hit then return hit end
    end
end
local completionInfo={}
function shell.setCompletionFunction(file,fn)
    checkShell(1,file,"string")
    checkShell(2,fn,"function")
    completionInfo[file]={fnComplete=fn}
end
local readyCompletions=false
function shell.getCompletionInfo()
    if not readyCompletions then
        local mine=completionInfo
        completionInfo={}
        dofile("rom/modules/main/glyph/prompt.lua")
        for file,info in pairs(mine) do completionInfo[file]=info end
        readyCompletions=true
    end
    return completionInfo
end
-- Keep resolved paths for this keystroke only. Searching the drive again for
-- every suggested program would cost a world call for each file and folder.
local function programHints(text)
    local hidden=settings.get("shell.autocomplete_hidden")
    if text:find("[/\\]") then
        return fs.complete(text,dir,{include_hidden=hidden,include_dirs=false,include_files=true})
    end
    local names,paths=programList(false,text)
    local results,seen={},{}
    local function add(s)
        if not seen[s] then results[#results+1]=s seen[s]=true end
    end
    for _,suffix in ipairs(choices(text,names)) do add(suffix) end
    for name in pairs(aliases) do
        if #name>#text and name:sub(1,#text)==text then add(name:sub(#text+1)) end
    end
    for _,suffix in ipairs(fs.complete(text,dir,{include_hidden=hidden,include_dirs=false,include_files=false})) do
        add(suffix)
    end
    table.sort(results)
    return results,paths
end
function shell.completeProgram(text)
    checkShell(1,text,"string")
    return (programHints(text))
end
function shell.complete(line)
    checkShell(1,line,"string")
    local previous=words(line)
    local text=line:sub(-1)==" " and "" or table.remove(previous)
    if text==nil then return nil end
    local info=shell.getCompletionInfo()
    if #previous==0 then
        if info[shell.resolveProgram(text)] then return {" "} end
        local results,paths=programHints(text)
        for i,suffix in ipairs(results) do
            local name=text..suffix
            local file=paths and not aliases[name] and paths[name] or shell.resolveProgram(name)
            if info[file] then results[i]=suffix.." " end
        end
        return results
    end
    local handler=info[shell.resolveProgram(previous[1])]
    if handler then return handler.fnComplete(shell,#previous,text,previous) end
    return nil
end
