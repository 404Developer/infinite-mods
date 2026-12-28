fs={}
-- Normalising a relative path is separate from opening a file. A leading ".."
-- survives composition, but it can never be used to address a mounted volume.
local function pathParts(pattern,...)
    local parts={}
    for i=1,select("#",...) do
        local path=checkArg(i,select(i,...),"string"):gsub(pattern,"")
        for part in path:gmatch("[^/\\]+") do
            -- Limit each name independently after trimming. The cutoff itself
            -- may expose a trailing space which must also be removed.
            part=part:gsub("^ +",""):sub(1,255):gsub(" +$","")
            if part==".." then
                if #parts>0 and parts[#parts]~=".." then parts[#parts]=nil
                else parts[#parts+1]=".." end
            elseif not part:match("^[%. ]*$") then parts[#parts+1]=part end
        end
    end
    return table.concat(parts,"/")
end
function fs.combine(...) return pathParts('[%z\1-\31":<>|]',...) end
local function filePath(path) return pathParts('[%z\1-\31"*:?<>|]',path) end
function fs.getName(path) return fs.combine(path):match("[^/]+$") or "root" end
function fs.getDir(path)
    path=fs.combine(path)
    if path=="" then return ".." end
    if path==".." or path:sub(-3)=="/.." then return path.."/.." end
    return path:match("^(.*)/") or ""
end
local function file(op,path,...)
    path=filePath(path)
    if path==".." or path:sub(1,3)=="../" then
        if op=="dir" or op=="exists" then return "false" end
        if op=="drive" then return end
        error("/"..path..": Invalid Path",0)
    end
    return rpc("file",op,path,...)
end
-- Only the built-in ROM stays constant for this computer's lifetime.
-- Read writable folders and removable media again on every completion.
local romFolders={}
local function folderEntries(folder)
    folder=filePath(folder)
    if folder==".." or folder:sub(1,3)=="../" then return nil end
    if romFolders[folder] then return romFolders[folder] end
    local names={file("entries",folder)}
    if names[1]=="" then return nil end
    if folder=="rom" or folder:sub(1,4)=="rom/" then
        for _,name in ipairs(names) do names[name]=true end
        romFolders[folder]=names
    end
    return names
end
function fs.list(path) return {file("list",path)} end
function fs.exists(path) return bool(file("exists",path)) end
function fs.isDir(path) return bool(file("dir",path)) end
function fs.isReadOnly(path) return bool(file("readonly",path)) end
function fs.getSize(path) return tonumber(file("size",path)) end
function fs.getDrive(path) return file("drive",path) end
function fs.isDriveRoot(path)
    checkArg(1,path,"string")
    path=fs.combine(path)
    if path=="" then return true end
    local drive=fs.getDrive(path)
    return drive~=nil and drive~=fs.getDrive(fs.getDir(path))
end
function fs.getFreeSpace(path) local n=file("free",path) return tonumber(n) or n end
function fs.getCapacity(path) return tonumber(file("capacity",path)) end
function fs.makeDir(path) file("mkdir",path) end
function fs.delete(path) file("delete",path) end
-- Save a whole editor buffer with a single capacity check before replacing the old file.
function fs.writeFile(path,contents)
    assert(type(contents)=="string","Expected text or bytes")
    file("save",path,contents)
end
function fs.attributes(path)
    local size,dir,ro,created,modified=file("attributes",path)
    return {size=tonumber(size),isDir=bool(dir),isReadOnly=bool(ro),created=tonumber(created),
        modified=tonumber(modified),modification=tonumber(modified)}
end
-- Track files across tabs. Collected handles, HTTP responses and incoming
-- transfer streams do not consume one of the computer's file slots.
local openFiles=setmetatable({},{__mode="k"})
openFileLimit=tonumber(openFileLimit) or 128
local function canOpen()
    if openFileLimit==0 then return true end
    local count=0
    for _ in pairs(openFiles) do count=count+1 end
    if count<openFileLimit then return true end
    for h,entry in pairs(openFiles) do
        if entry.removable and file("valid",entry.path,entry.drive)~="ok" then
            openFiles[h]=nil
            count=count-1
        end
    end
    return count<openFileLimit
end
local writeHandle=_GLYPH_WRITE
_GLYPH_WRITE=nil
local function byteHandle(path,mode,data,drive,capacity)
    local limit=math.max(1000000,tonumber(capacity) or 0,#data)+1
    local readMode=mode:sub(1,1)=="r"
    local binary=mode:find("b")
    local append=mode:sub(1,1)=="a"
    local pos,closed,dirty=append and #data+1 or 1,false,false
    local handle={}
    local removable=drive and drive:sub(1,6)=="media/"
    local live=removable or drive and drive:sub(1,9)=="internal/"
    local checked=serviceCount
    local function shut()
        closed=true
        openFiles[handle]=nil
        data=""
    end
    local function check(reading,writing)
        if closed or drive and not openFiles[handle] then error("attempt to use a closed file",3) end
        -- Reuse the local bytes only while the interpreter has not yielded to
        -- the host. Another handle or an editor can change them between calls.
        if live and checked~=serviceCount and (reading or removable and not writing) then
            local state,current=file(reading and "refresh" or "valid",path,drive)
            if state~="ok" then shut() error("attempt to use a closed file",3) end
            if reading then data=current checked=serviceCount end
        end
    end
    if drive then openFiles[handle]={path=path,drive=drive,removable=removable} end
    local function seek(whence,off)
        if whence~=nil then checkArg(1,whence,"string") end
        if off~=nil then off=math.modf(finite(2,off)) end
        check(whence=="end")
        local base=({set=1,cur=pos,["end"]=#data+1})[whence or "cur"]
        if not base then error("bad argument #1 to 'seek' (invalid option '"..whence.."')",2) end
        local nextPos=base+(off or 0)
        if nextPos<1 then return nil,"Position is negative" end
        if not (nextPos<=9007199254740992) then return nil,"Out of range" end
        pos=nextPos
        return pos-1
    end
    if not append then handle.seek=seek end
    if readMode or mode:find("+",1,true) then
        function handle.readAll()
            check(true)
            if pos>#data then return "" end
            local s=data:sub(pos)
            pos=pos+#s
            return s
        end
        function handle.read(n)
            check(true)
            if n~=nil then
                n=int32(1,n)
                if n<0 then error("Cannot read a negative number of bytes",2) end
            end
            -- Raw handles return no values at EOF. readAll still returns "".
            if pos>#data then return end
            if binary and not n then pos=pos+1 return data:byte(pos-1) end
            local s=data:sub(pos,pos+(n or 1)-1) pos=pos+#s return s
        end
        function handle.readLine(keep)
            if keep~=nil then checkArg(1,keep,"boolean") end
            check(true)
            if pos>#data then return end
            local last=data:find("\n",pos,true)
            if not last then return handle.readAll() end
            local s=data:sub(pos,keep and last or last-1)
            pos=last+1
            if not keep then s=s:gsub("\r$","") end
            return s
        end
    end
    if not readMode or mode:find("+",1,true) then
        function handle.write(s)
            check(false,writeHandle~=nil)
            if binary and type(s)=="number" then
                local value=s==s and math.max(-2147483648,math.min(2147483647,s)) or 0
                s=string.char(math.modf(value)%256)
            else s=tostring(s) end
            if live then
                if not append and pos+#s>limit then
                    if #s==0 then return end
                    error("Out of space",2)
                end
                if writeHandle then
                    if flushPanel then flushPanel() end
                    serviceCount=serviceCount+1
                    gameSample=nil
                    local offset=writeHandle(drive,append and -1 or pos-1,s)
                    if offset then
                        if offset<0 then shut() error("attempt to use a closed file",2) end
                        pos=offset+1
                        return
                    end
                end
                local state,offset=file("update",path,drive,append and -1 or pos-1,s)
                if state~="ok" then shut() error("attempt to use a closed file",2) end
                pos=tonumber(offset)+1
                return
            end
            if pos+#s>limit then error("File too large",2) end
            data=data:sub(1,pos-1)..("\0"):rep(math.max(0,pos-1-#data))..s..data:sub(pos+#s)
            pos=pos+#s dirty=true
        end
        function handle.writeLine(s) handle.write(tostring(s).."\n") end
        function handle.flush() check() if dirty then file("write",path,data,drive) dirty=false end end
    end
    function handle.close() check() if dirty then handle.flush() end shut() end
    return handle
end
function fs.open(path,mode)
    checkArg(1,path,"string") checkArg(2,mode,"string")
    mode=mode:gsub("^([rw])b%+$","%1+b")
    if not mode:match("^[rwa]b?$") and not mode:match("^[rw]%+b?$") then error("Unsupported mode",2) end
    if not canOpen() then return nil,"Too many files already open" end
    local ok,data,drive,capacity=pcall(file,"open",path,mode)
    if not ok then return nil,data end
    return byteHandle(path,mode,data,drive,capacity)
end
transferEvent=function(event)
    local files={}
    for i=2,event.n-1,2 do
        local name=event[i]
        local handle=byteHandle(name,"rb",event[i+1])
        function handle.getName() return name end
        files[#files+1]=handle
    end
    -- An optional receipt follows the name/content pairs. Reading the event
    -- alone does not accept the transfer. All listeners share the same receipt.
    local receipt=event.n%2==0 and event[event.n]
    return {getFiles=function()
        if receipt then rpc("received",receipt) receipt=nil end
        return {table.unpack(files)}
    end}
end
function fs.copy(a,b) file("copy",a,filePath(checkArg(2,b,"string"))) end
function fs.move(a,b) file("move",a,filePath(checkArg(2,b,"string"))) end
function loadfile(path,mode,env)
    if type(mode)=="table" and env==nil then env,mode=mode,nil end
    checkArg(1,path,"string")
    if mode~=nil then checkArg(2,mode,"string") end
    if env~=nil then checkArg(3,env,"table") end
    local f,err=fs.open(path,"r")
    if not f then return nil,err end
    local s=f.readAll() f.close()
    return load(s,"@"..path,"t",env or _G)
end
function dofile(path)
    checkArg(1,path,"string")
    local fn,why=loadfile(path)
    if not fn then
        if not fs.exists(path) or fs.isDir(path) then error("File not found",2) end
        error(why,2)
    end
    return fn()
end
do
    local loading={}
    function os.loadAPI(path)
        checkArg(1,path,"string")
        local name=fs.getName(path):gsub("%.lua$","")
        if loading[name] then return false end
        local env=setmetatable({},{__index=_G})
        local fn,err=loadfile(path,"t",env)
        if not fn then printError(err) return false end
        loading[name]=true
        local ok,msg=pcall(fn)
        loading[name]=nil
        if not ok then printError(msg) return false end
        local exports={}
        for k,v in pairs(env) do exports[k]=v end
        _G[name]=exports
        return true
    end
    function os.unloadAPI(name)
        checkArg(1,name,"string")
        if name~="_G" then _G[name]=nil end
    end
end
local newPackage=dofile("rom/modules/main/cc/require.lua").make
local serverModules={}
local function makePackage(env,root)
    local import,pkg=newPackage(env,root)
    for name,load in pairs(serverModules) do pkg.preload[name]=load end
    return import,pkg
end
require,package=makePackage(_G,"")
-- A malformed settings file can be read before the user allows any startup programs.
-- The recovery parser and its imports must come from the read-only ROM.
systemModule=function(name)
    local env=setmetatable({},{__index=_G})
    env.require,env.package=newPackage(env,"")
    env.package.path="/rom/modules/main/?.lua;/rom/modules/main/?/init.lua"
    return env.require(name)
end
settings=assert(loadfile("rom/apis/settings.lua","t",setmetatable({},{__index=_G})))(systemModule)
settings.define("shell.allow_startup",{type="boolean",default=true,description="Run local startup files when booting."})
settings.define("shell.allow_disk_startup",{type="boolean",default=kind~="Runic_Terminal",description="Boot from the first attached Disk with startup files before local files."})
settings.define("motd.path",{type="string",default="/rom/motd.txt:/motd.txt",description="Message files separated by colons."})
settings.define("shell.autocomplete",{type="boolean",default=true,description="Suggest programs and arguments at the prompt."})
settings.define("motd.enable",{type="boolean",default=not pocketSize,description="Show a message at boot."})
settings.define("edit.default_extension",{type="string",default="lua",description="Extension to add to new program names. Leave empty to keep the exact name."})
settings.define("paint.default_extension",{type="string",default="nfp",description="Extension for new pictures. Leave empty to keep the exact name."})
settings.define("list.show_hidden",{type="boolean",default=false,description="Include names starting with a dot in directory listings."})
settings.define("bios.strict_globals",{type="boolean",default=false,description="Reject implicit globals in new programs."})
if native.isColor() then
    settings.define("bios.use_multishell",{type="boolean",default=true,description="Allow tabs on this computer after reboot."})
end
settings.define("lua.function_args",{type="boolean",default=true,description="Show function parameters at the Lua prompt."})
settings.define("lua.function_source",{type="boolean",default=false,description="Show function locations at the Lua prompt."})
settings.define("shell.autocomplete_hidden",{type="boolean",default=false,description="Suggest hidden files by default."})
settings.define("lua.autocomplete",{type="boolean",default=true,description="Suggest Lua names at the interactive prompt."})
settings.define("edit.autocomplete",{type="boolean",default=true,description="Suggest Lua names in the screen editor."})
settings.define("pastebin.url",{type="string",default="",description="Base URL of a server-approved text sharing service."})
settings.define("lua.warn_against_use_of_local",{type="boolean",default=true,description="Explain local scope in the interactive prompt."})
