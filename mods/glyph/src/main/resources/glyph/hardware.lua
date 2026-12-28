local sides={"bottom","top","back","front","right","left"}
local function signals(side)
    local function face(s)
        if type(s)~="string" then
            local mt=getmetatable(s)
            local actual=type(mt)=="table" and type(mt.__name)=="string" and mt.__name or type(s)
            error("bad argument #1 (string expected, got "..actual..")",3)
        end
        for _,key in ipairs(sides) do if key==s:lower() then return key end end
        error("bad argument #1 (unknown option "..s..")",3)
    end
    local function apply(cmd,s,v) return tonumber(rpc("signal",side,cmd,s,v)) end
    local t={getSides=function() return {unpack(sides)} end}
    for _,io in ipairs({"Input","Output"}) do
        t["getAnalog"..io]=function(s) return apply("get"..io,face(s)) end
        t["getAnalogue"..io]=t["getAnalog"..io]
        t["get"..io]=function(s) return apply("get"..io,face(s))>0 end
        t["getBundled"..io]=function(s) return apply("getBundled"..io,face(s)) end
    end
    function t.setAnalogOutput(s,n)
        s=face(s)
        n=math.modf(finite(2,n))
        if n<0 or n>15 then error("Expected number in range 0-15",2) end
        apply("set",s,n)
    end
    t.setAnalogueOutput=t.setAnalogOutput
    function t.setOutput(s,on)
        s=face(s)
        checkArg(2,on,"boolean")
        apply("set",s,on and 15 or 0)
    end
    function t.setBundledOutput(s,n) apply("bundle",face(s),bit32.band(finite(2,n),65535)) end
    function t.testBundledInput(s,mask)
        local name,channels=face(s),finite(2,mask)
        return colors.test(apply("getBundledInput",name),channels)
    end
    return t
end
redstone=signals("")
rs=redstone
local function awaitTask(id)
    while true do
        local _,task,worked,ok,lines,count=os.pullEvent("task_complete")
        if task==id then
            if not worked then return false,{tostring(ok)} end
            return ok,lines,count
        end
    end
end
local function tagSet(text)
    local tags={}
    for name in text:gmatch("[^\n]+") do tags[name]=true end
    return tags
end
local function addDetails(entry,json)
    if json and json~="" then
        local extra=textutils.unserializeJSON(json)
        if extra then for key,value in pairs(extra) do entry[key]=value end end
    end
    return entry
end
local function blockInfo(fields,i)
    local info=addDetails({name=fields[i],state={variant=fields[i+1],rotation=tonumber(fields[i+2]),facing=fields[i+6]},
        material=fields[i+3],opacity=fields[i+4],group=fields[i+5],tags=tagSet(fields[i+7])},fields[i+8])
    local fluid=info.fluid
    if fluid then
        if info.material=="Liquid" then
            -- A source has level zero. Flowing layers get thinner as the level rises.
            info.state.level=fluid.source and 0 or (fluid.level>=8 and 8 or 8-fluid.level)
        elseif fluid.name=="Water" then info.state.waterlogged=true end
    end
    return info
end
if kind=="Runic_Terminal" then
    commands={async={}}
    local function call(action,...) return rpc("commands",action,...) end
    function commands.getBlockPosition() return numeric(call("position")) end
    function commands.getDimension() return call("dimension") end
    function commands.list(...) return {call("list",...)} end
    function commands.execAsync(line) return tonumber(call("submit",line)) end
    function commands.exec(line) return awaitTask(commands.execAsync(line)) end
    function commands.getBlockInfos(x1,y1,z1,x2,y2,z2,dimension)
        x1,y1,z1=int32(1,x1),int32(2,y1),int32(3,z1)
        x2,y2,z2=int32(4,x2),int32(5,y2),int32(6,z2)
        if dimension~=nil then checkArg(7,dimension,"string") end
        if dimension=="" then error("Invalid dimension name",2) end
        if x1>x2 then x1,x2=x2,x1 end
        if y1>y2 then y1,y2=y2,y1 end
        if z1>z2 then z1,z2=z2,z1 end
        if x1< -30000000 or z1< -30000000 or x2>30000000 or z2>30000000 or y1<0 or y2>=320 then
            error("Co-ordinates out of range",2)
        end
        if (x2-x1+1)*(y2-y1+1)*(z2-z1+1)>4096 then error("Too many blocks",2) end
        local out,batch={},{}
        local function readBatch()
            if #batch==0 then return end
            local data={call("inspect",dimension or "",unpack(batch))}
            for i=1,#data,9 do out[#out+1]=blockInfo(data,i) end
            batch={}
        end
        for y=y1,y2 do for z=z1,z2 do for x=x1,x2 do
            batch[#batch+1]=x
            batch[#batch+1]=y
            batch[#batch+1]=z
            if #batch==384 then readBatch() end
        end end end
        readBatch()
        return out
    end
    function commands.getBlockInfo(x,y,z,dimension)
        if dimension~=nil then checkArg(4,dimension,"string") end
        return commands.getBlockInfos(x,y,z,x,y,z,dimension)[1]
    end
    function commands.getEntities(selector)
        checkArg(1,selector,"string")
        local out,why=textutils.unserializeJSON(call("entities",selector))
        if not out then error(why or "Invalid entity data",2) end
        return out
    end
    local native={}
    for k,v in pairs(commands) do if type(v)=="function" then native[k]=v end end
    commands.native=native
    local function wrappers(exec,path)
        path=path or {}
        return {__index=function(_,name)
            if type(name)~="string" or not name:match("^[%w_%-]+$") then return end
            for _,key in ipairs(commands.list(unpack(path))) do
                if key==name then
                    local branch={unpack(path)}
                    branch[#branch+1]=key
                    local function run(...)
                        local words={unpack(branch)}
                        for _,v in ipairs({...}) do
                            words[#words+1]=type(v)=="table" and textutils.serializeJSON(v,{nbt_style=true}) or tostring(v)
                        end
                        return exec(table.concat(words," "))
                    end
                    if #commands.list(unpack(branch))==0 then return run end
                    local methods=wrappers(exec,branch)
                    methods.__call=function(_,...) return run(...) end
                    return setmetatable({},methods)
                end
            end
        end}
    end
    setmetatable(commands,wrappers(commands.exec))
    setmetatable(commands.async,wrappers(commands.execAsync))
end
local function itemInfo(name,count,limit,variant,health,maxHealth,fuel,tags,details)
    if not name or name=="" then return nil end
    local entry={name=name,count=tonumber(count),maxCount=tonumber(limit)}
    if variant and variant~="" then entry.nbt=variant end
    if health then
        entry.displayName=name:gsub("_"," ")
        entry.tags=tagSet(tags)
        entry.fuel=tonumber(fuel)
        local max=tonumber(maxHealth)
        if max>0 then
            entry.maxDamage=max
            entry.damage=math.max(0,max-tonumber(health))
            entry.durability=tonumber(health)/max
        end
    end
    addDetails(entry,details)
    if entry.potionEffects then
        for _,effect in ipairs(entry.potionEffects) do
            if effect.duration=="infinite" then effect.duration=math.huge end
        end
    end
    return entry
end
local crafted=0
local function craft(call,count,recipe)
    crafted=0
    if count~=nil and count~="all" then
        checkArg(1,count,"number")
        count=math.modf(count)
        if not (count>=0 and count<=64) then error("Crafting count "..count.." out of range",3) end
    end
    local ok,amount=call("craft",count,recipe)
    if not bool(ok) then return false,amount end
    crafted=tonumber(amount) or 0
    return true
end
if kind:find("Rover") then
    turtle={}
    roverEvent=function(event)
        local id,cmd,ok=tonumber(event[2]),event[3],bool(event[4])
        if ok and cmd:sub(1,7)=="inspect" then
            return table.pack("turtle_response",id,true,blockInfo(event,5))
        end
        return table.pack("turtle_response",id,ok,unpack(event,5,event.n))
    end
    local function act(cmd,...)
        local reply=table.pack(rpc("rover",cmd,...))
        if reply[1]~="queued" then return unpack(reply,1,reply.n) end
        local id=tonumber(reply[2])
        while true do
            local response=table.pack(os.pullEvent("turtle_response"))
            if response[2]==id and type(response[3])=="boolean" then
                return tostring(response[3]),unpack(response,4,response.n)
            end
        end
    end
    function turtle.craft(count,recipe) return craft(act,count,recipe) end
    function turtle.getLastCraftCount() return crafted end
    local function slotNumber(value,optional)
        if optional and value==nil then return end
        checkArg(1,value,"number")
        local index=math.modf(value)
        if not (index>=1 and index<=16) then error("Slot number "..index.." out of range",3) end
        return index
    end
    local function amount(value,index,refuel)
        if value==nil then return nil end
        checkArg(index,value,"number")
        local n=math.modf(value)
        if not (n>=0 and n<math.huge) then
            error((refuel and "Refuel" or "Item").." count "..n.." out of range",3)
        end
        return math.min(n,2147483647)
    end
    for _,method in ipairs(names("forward back up down turnLeft turnRight equipLeft equipRight unequipLeft unequipRight")) do
        turtle[method]=function() return outcome(act(method)) end
    end
    function turtle.select(slot) return outcome(act("select",slotNumber(slot))) end
    function turtle.compareTo(slot) return outcome(act("compareTo",slotNumber(slot))) end
    function turtle.transferTo(slot,count) return outcome(act("transferTo",slotNumber(slot),amount(count,2))) end
    function turtle.refuel(count) return outcome(act("refuel",amount(count,1,true))) end
    for _,suffix in ipairs({"","Up","Down"}) do
        for _,method in ipairs(names("dig attack")) do
            turtle[method..suffix]=function(side)
                if side~=nil then
                    checkArg(1,side,"string")
                    if side:lower()~="left" and side:lower()~="right" then
                        error("bad argument #1 (unknown option "..side..")",2)
                    end
                    side=side:lower()
                end
                return outcome(act(method..suffix,side))
            end
        end
        for _,method in ipairs(names("suck drop")) do
            turtle[method..suffix]=function(count) return outcome(act(method..suffix,amount(count,1))) end
        end
        turtle["sweep"..suffix]=function(count)
            return outcome(act("suck"..suffix,amount(count,1) or 2147483647,"sweep"))
        end
        for _,method in ipairs(names("detect compare")) do
            turtle[method..suffix]=function() return bool(act(method..suffix)) end
        end
        turtle["place"..suffix]=function(text)
            if text~=nil then checkArg(1,text,"string") end
            return outcome(act("place"..suffix,text))
        end
        turtle["inspect"..suffix]=function()
            local fields={act("inspect"..suffix)}
            if not bool(fields[1]) then return false,fields[2] end
            return true,fields[2]
        end
    end
    function turtle.getSelectedSlot() return tonumber(act("getSelectedSlot")) end
    function turtle.dye() return outcome(act("dye")) end
    function turtle.getColour() return tonumber(act("getColour")) end
    turtle.getColor=turtle.getColour
    for _,method in ipairs(names("getItemCount getItemSpace getFuelValue")) do
        turtle[method]=function(slot) return tonumber(act(method,slotNumber(slot,true))) end
    end
    for _,method in ipairs(names("getFuelLevel getFuelLimit")) do
        turtle[method]=function()
            local value=act(method)
            return value=="unlimited" and value or tonumber(value)
        end
    end
    function turtle.getItemDetail(slot,detailed)
        if detailed~=nil then checkArg(2,detailed,"boolean") end
        return itemInfo(act("getItemDetail",slotNumber(slot,true),detailed))
    end
    function turtle.getEquippedLeft() return itemInfo(act("getEquippedLeft")) end
    function turtle.getEquippedRight() return itemInfo(act("getEquippedRight")) end
    local native={}
    for name,fn in pairs(turtle) do native[name]=fn end
    turtle.native=native
end
if kind:find("Pocket") then
    pocket={}
    function pocket.equipBack(name) return outcome(rpc("pocket","equipBack",name)) end
    function pocket.unequipBack() return outcome(rpc("pocket","unequipBack")) end
    function pocket.getEquippedBack() return itemInfo(rpc("pocket","getEquippedBack")) end
end

local mounted={}
invalidate=function(side) mounted[side],screens[side],refresh[side]=nil,nil,nil end
local function discover()
    local response=rpc("devices")
    local map,list,methods={},{},{}
    for side,kinds,functions in response:gmatch("([^\t]+)\t([^\t]+)\t([^\n]*)\n") do
        map[side]=kinds
        methods[side]=functions
        list[#list+1]=side
    end
    return map,list,methods,serviceCount
end
local function addMethods(t,methods,call)
    -- Add-on methods use a JSON field per value to retain nil arguments and
    -- trailing nil results. The server resolves the device again on each call.
    for _,name in ipairs(names(methods or "")) do
        t[name]=function(...)
            local args=table.pack(...)
            for i=1,args.n do
                args[i]=args[i]==nil and "null" or textutils.serializeJSON(args[i],{allow_repetitions=true})
            end
            local reply=table.pack(call("invoke",name,unpack(args,1,args.n)))
            for i=1,reply.n do
                local field=reply[i]
                local binding=field:sub(1,1)=="@"
                local value,why=textutils.unserializeJSON(binding and field:sub(2) or field)
                if why then error(why,2) end
                -- References have no server handle. Even a saved function
                -- goes through device discovery and permissions on every call.
                if binding then
                    if type(value)=="string" then value=t[value]
                    else for key,method in pairs(value) do value[key]=t[method] end end
                end
                reply[i]=value
            end
            return unpack(reply,1,reply.n)
        end
    end
    return t
end
local function installLibraries()
    for key,global,module,methods in (libraries or ""):gmatch("(%d+)|([%w_]*)|([%w_%.]*)|([%w_ ]+)\n") do
        local function call(method,...) return rpc("library",key,method,...) end
        local function create() return addMethods({},methods,call) end
        if global~="" and rawget(_G,global)==nil then _G[global]=create() end
        if module~="" then
            serverModules[module]=create
            package.preload[module]=create
        end
    end
end
local function bindings(side,types,methods,checked)
    if not types then
        if mounted[side] then invalidate(side) end
        return nil
    end
    local cached=mounted[side]
    if cached and cached.types==types and cached.methods==methods then
        cached.checked=checked
        return cached.api
    end
    local binding={types=types,methods=methods,checked=checked}
    local function call(method,...) return serviceRequest(binding,"peripheral",side,method,...) end
    local function index(i,n)
        n=finite(i,n)
        return math.max(-2147483648,math.min(2147483647,n<0 and math.ceil(n) or math.floor(n)))
    end
    local extra,hidden=(methods or ""):match("^([^|]*)|(.*)$")
    local t=addMethods({},extra or methods,call)
    local explicit
    if hidden then
        explicit={}
        for key in hidden:gmatch("%S+") do explicit[key]=t[key] end
    end
    for _,typ in ipairs(names(types)) do
        if typ=="monitor" then
            t=makePanel(side,call)
        elseif typ=="redstone_relay" then t=signals(side)
        elseif typ=="command" then
            function t.getCommand() return call("getCommand") end
            function t.setCommand(line) call("setCommand",line) end
            function t.runCommand()
                local ok,lines=awaitTask(tonumber(call("runCommand")))
                if ok then return true end
                return false,lines[1]
            end
        elseif typ=="modem" then
            function t.open(n) call("open",finite(1,n)) end
            function t.close(n) call("close",finite(1,n)) end
            function t.closeAll() call("closeAll") end
            function t.isOpen(n) return bool(call("isOpen",finite(1,n))) end
            function t.isWireless() return bool(call("isWireless")) end
            function t.getRange() local r=tonumber(call("getRange")) return r<0 and math.huge or r end
            function t.getPosition() return numeric(call("getPosition")) end
            function t.transmit(channel,reply,message)
                call("transmit",finite(1,channel),finite(2,reply),encodePacket(message))
            end
        end
        if typ=="peripheral_hub" then
            if t.isWireless then function t.getNameLocal() return call("getNameLocal") end end
            function t.getNamesRemote() return names(call("getNamesRemote")) end
            function t.isPresentRemote(s)
                checkArg(1,s,"string")
                for _,name in ipairs(t.getNamesRemote()) do if s==name then return true end end
                return false
            end
            function t.getTypeRemote(s) if t.isPresentRemote(s) then return peripheral.getType(s) end end
            function t.hasTypeRemote(s,k)
                checkArg(1,s,"string")
                checkArg(2,k,"string")
                if t.isPresentRemote(s) then return peripheral.hasType(s,k) end
            end
            function t.getMethodsRemote(s) if t.isPresentRemote(s) then return peripheral.getMethods(s) end end
            function t.callRemote(s,method,...)
                checkArg(1,s,"string")
                checkArg(2,method,"string")
                if not t.isPresentRemote(s) then error("No peripheral: "..s,2) end
                return peripheral.call(s,method,...)
            end
        elseif typ=="drive" then
            for _,k in ipairs(names("isDiskPresent hasData hasAudio")) do t[k]=function() return bool(call(k)) end end
            function t.getDiskLabel()
                local value,assigned=call("getDiskLabel")
                if assigned=="true" then return value end
                if assigned=="false" then return nil end
            end
            function t.getMountPath()
                local value=call("getMountPath")
                if value~="" then return value end
                return nil
            end
            function t.getAudioTitle()
                local title=call("getAudioTitle")
                if title==nil then return false end
                if title~="" then return title end
                return nil
            end
            function t.getDiskID()
                local id=call("getDiskID")
                if id~="" then return tonumber(id) end
            end
            function t.setDiskLabel(s)
                if s==nil then call("setDiskLabel")
                else call("setDiskLabel",checkArg(1,s,"string")) end
            end
            function t.ejectDisk() call("ejectDisk") end
            function t.playAudio() call("playAudio") end
            function t.stopAudio() call("stopAudio") end
        elseif typ=="printer" then
            function t.getInkColor() return tonumber(call("getInkColor")) end
            function t.setInkColor(value) call("setInkColor",value) end
            t.getInkColour,t.setInkColour=t.getInkColor,t.setInkColor
            function t.getPageSize() return numeric(call("getPageSize")) end
            function t.getCursorPos() return numeric(call("getCursorPos")) end
            for _,k in ipairs(names("getInkLevel getPaperLevel")) do t[k]=function() return tonumber(call(k)) end end
            for _,k in ipairs(names("newPage endPage")) do t[k]=function() return bool(call(k)) end end
            function t.setPageTitle(title)
                if title~=nil then checkArg(1,title,"string") end
                call("setPageTitle",title or "")
            end
            function t.setCursorPos(x,y) call("setCursorPos",index(1,x),index(2,y)) end
            function t.write(value) call("write",tostring(value)) end
        elseif typ=="speaker" then
            function t.stop() call("stop") end
            for _,k in ipairs({"playNote","playSound"}) do
                t[k]=function(name,volume,pitch)
                    checkArg(1,name,"string")
                    if volume~=nil then finite(2,volume) end
                    if pitch~=nil then finite(3,pitch) end
                    return bool(call(k,name,volume,pitch))
                end
            end
            function t.playAudio(samples,volume)
                checkArg(1,samples,"table")
                if volume~=nil then volume=math.min(3,math.max(0,finite(2,volume))) end
                if #samples==0 then error("Cannot play empty audio",2) end
                if #samples>131072 then error("Audio data is too large",2) end
                local blocks,bytes={},{}
                for i=1,#samples,128 do
                    local count=math.min(128,#samples-i+1)
                    for j=1,count do
                        local n=samples[i+j-1]
                        if type(n)~="number" or not (n>-129 and n<128) then
                            error("table item #"..(i+j-1).." must be between -128 and 127",2)
                        end
                        bytes[j]=math.modf(n)%256
                    end
                    blocks[#blocks+1]=string.char(unpack(bytes,1,count))
                end
                return bool(call("playAudio",table.concat(blocks),volume))
            end
        elseif typ=="workbench" then
            function t.craft(count,recipe) return craft(call,count,recipe) end
        elseif typ=="computer" or typ=="turtle" then
            function t.getID() return tonumber(call("getID")) end
            function t.getLabel()
                local v=call("getLabel")
                return v
            end
            function t.isOn() return bool(call("isOn")) end
            for _,k in ipairs(names("turnOn shutdown reboot")) do t[k]=function() call(k) end end
        elseif typ=="inventory" then
            function t.list()
                local values=call("list")
                local result={}
                for slot,name,count,limit,variant in values:gmatch("(%d+)\t([^\t]+)\t(%d+)\t(%d+)\t([^\n]*)\n") do
                    result[tonumber(slot)]=itemInfo(name,count,limit,variant)
                end
                return result
            end
            function t.size() return tonumber(call("size")) end
            function t.getItemLimit(slot) return tonumber(call("getItemLimit",index(1,slot))) end
            function t.getItemDetail(slot) return itemInfo(call("getItemDetail",index(1,slot))) end
            for _,k in ipairs(names("pushItems pullItems")) do
                t[k]=function(name,from,limit,to)
                    if types=="field_case inventory" and type(name)~="string" then
                        if k=="pullItems" and name==nil then return tonumber(call(k,"@cargo")) end
                        name,from,limit,to="@cargo",name,from,limit
                    end
                    checkArg(1,name,"string")
                    from=index(2,from)
                    if limit~=nil then limit=index(3,limit) end
                    if to~=nil then to=index(4,to) end
                    return tonumber(call(k,name,from,limit,to))
                end
            end
        elseif typ=="energy_storage" or typ=="kinetic" then
            for _,k in ipairs(names(typ=="kinetic" and "getSpeed" or "getEnergy getEnergyCapacity")) do
                t[k]=function() return tonumber(call(k)) end
            end
        elseif typ=="fluid_storage" then
            function t.tanks()
                local data={call("tanks")}
                local tanks={}
                for i=1,#data,4 do
                    tanks[tonumber(data[i])]={name=data[i+1],amount=tonumber(data[i+2]),capacity=tonumber(data[i+3])}
                end
                return tanks
            end
            for _,method in ipairs({"pushFluid","pullFluid"}) do
                t[method]=function(target,limit,fluid)
                    checkArg(1,target,"string")
                    if limit~=nil then limit=index(2,limit) end
                    if fluid~=nil then
                        checkArg(3,fluid,"string")
                        if fluid=="" then error("Unknown fluid ''",2) end
                    end
                    return tonumber(call(method,target,limit,fluid))
                end
            end
        end
    end
    if hidden then
        for key in hidden:gmatch("%S+") do t[key]=explicit[key] end
    end
    binding.api=t
    mounted[side]=binding
    return t
end
-- Recheck after a host interaction, even if Lua has not pulled the detach
-- event. Consecutive Display strokes can still share one validated batch.
local function lookup(side)
    local cached=mounted[side]
    if cached and cached.checked==serviceCount then return cached.api end
    local types,methods=rpc("devices",side)
    return bindings(side,types,methods,serviceCount)
end
do
    local function api(name)
        return assert(loadfile("rom/apis/"..name..".lua","t",setmetatable({},{__index=_G})))
    end
    peripheral=api("peripheral")({check=checkArg,split=names,discover=discover,bind=bindings,lookup=lookup})
    disk=api("disk")()
end
do
    local start=assert(loadfile("rom/apis/rednet.lua","t",setmetatable({},{__index=_G})))
    rednet,rednetEvent=start(function(...) return rpc("rednet",...) end,encodePacket)
end
