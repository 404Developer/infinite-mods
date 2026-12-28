-- Register by resolved path so aliases inherit suggestions and local programs can override them.
local c=require("cc.shell.completion")
local function add(programs,...)
    local fn=c.build(...)
    for name in programs:gmatch("%S+") do shell.setCompletionFunction("rom/programs/"..name..".lua",fn) end
end
local function choose(items,space)
    return {c.choice,items,space}
end
local function peripheralOf(kind,space)
    return function(sh,part)
        local found={}
        for _,side in ipairs(peripheral.getNames()) do
            if peripheral.hasType(side,kind) then found[#found+1]=side end
        end
        return c.choice(sh,part,nil,found,space)
    end
end
local function nested(start)
    return {c.programWithArgs,start,many=true}
end
local function files(sh,part,prev,space)
    return c.dirOrFile(sh,part,prev,space)
end
add("cd list",c.dir)
add("mkdir",{c.dir,many=true})
add("type drive",files)
add("cat",{c.file,many=true})
add("delete",{files,many=true})
add("copy move",{files,true},{files,many=true})
add("rename",{files,true},files)
add("edit",function(sh,part,prev)
    local out=c.file(sh,part,prev)
    for _,option in ipairs(c.choice(sh,part,prev,{"--screen"},true)) do out[#out+1]=option end
    return out
end,function(sh,part,prev) if prev[2]=="--screen" then return c.file(sh,part,prev) end end)
add("help",function(_,part) return help.completeTopic(part) end)
add("set",{c.setting,true},function(sh,part,prev)
    if settings.getDetails(prev[2]).type=="boolean" then
        return c.choice(sh,part,prev,{"true","false","nil"})
    end
end)
add("alias",function(sh,part,prev)
    local names={}
    for k in pairs(sh.aliases()) do names[#names+1]=k end
    table.sort(names)
    return c.choice(sh,part,prev,names,true)
end,c.program)
add("shell",nested(2))
local display=peripheralOf("monitor",true)
add("monitor",function(sh,part,prev)
    local list=display(sh,part)
    for _,item in ipairs(c.choice(sh,part,prev,{"scale"},true)) do list[#list+1]=item end
    return list
end,{function(sh,part,prev)
    if prev[2]~="scale" then return c.programWithArgs(sh,part,prev,3) end
    if #prev==2 then return display(sh,part) end
    if #prev==3 then return c.choice(sh,part,prev,{"0.5","1","1.5","2","2.5","3","3.5","4","4.5","5"}) end
end,many=true})
add("clear",choose({"screen","palette","all"}))
add("id eject",c.peripheral)
add("label",choose({"get","get ","set ","clear","clear "}),c.peripheral)
add("gps",choose({"host","locate","local"}))
add("rednet/chat",choose({"host","join"},true))
add("fun/dj",choose({"play","stop"}),peripheralOf("drive"))
local speaker=peripheralOf("speaker")
add("fun/speaker",choose({"play","sound","stop"}),function(sh,part,prev)
    if prev[2]=="stop" then return speaker(sh,part) end
    if prev[2]=="play" then return c.file(sh,part,prev) end
end,function(sh,part,prev)
    if prev[2]=="play" then return speaker(sh,part) end
end,nil,function(sh,part,prev)
    if prev[2]=="sound" then return speaker(sh,part) end
end)
add("http/wget",choose({"run"},true),c.file)
add("http/pastebin",choose({"put","get","run"},true),function(sh,part,prev)
    if prev[2]=="put" then return c.file(sh,part,prev) end
end,c.file)
local wires={}
for key,value in pairs(colors) do if type(value)=="number" then wires[#wires+1]=key end end
table.sort(wires)
add("redstone",choose({"probe","set","pulse"}),function(sh,part,prev)
    local options=rs.getSides()
    if prev[2]=="probe" then options[#options+1]="all" end
    return c.choice(sh,part,prev,options)
end,function(sh,part,prev)
    if prev[2]~="set" and prev[2]~="pulse" then return end
    local out=c.choice(sh,part,prev,wires,true)
    if prev[2]=="set" then
        for _,s in ipairs(c.choice(sh,part,prev,{"true","false"})) do out[#out+1]=s end
    end
    return out
end,function(sh,part,prev)
    if prev[2]=="set" and colors[prev[4]] then return c.choice(sh,part,prev,{"true","false"}) end
end)
if term.native().isColor() then
    add("advanced/bg advanced/fg",nested(2))
    add("fun/advanced/paint",c.file)
end
if commands then add("command/exec",c.command) end
if turtle then
    local fit={"left","right"}
    local moves={"forward","back","left","right","up","down","fd","bk","lt","rt","dn"}
    add("turtle/go",function(sh,part,prev)
        if part:sub(1,1)=="-" then return c.choice(sh,part,prev,{"--once"},true) end
        return c.choice(sh,part,prev,moves,true)
    end,{c.choice,moves,true,many=true})
    add("turtle/turn",{c.choice,{"left","right","lt","rt"},true,many=true})
    add("turtle/equip",choose(fit),choose(fit))
    add("turtle/unequip",choose(fit),choose({"selected"}))
    add("turtle/refuel",function(sh,part,prev)
        if part:sub(1,1)=="-" then return c.choice(sh,part,prev,{"--selected"},true) end
        return c.choice(sh,part,prev,{"all"})
    end,function(sh,part,prev)
        if prev[2]=="--selected" then return c.choice(sh,part,prev,{"all"}) end
    end)
    add("turtle/tunnel",nil,choose({"narrow","return"}))
    add("turtle/excavate",nil,choose({"below"}))
    add("turtle/craft",choose({"0","all"}))
end
