local args={...}
local operation=args[1]
local function side(name)
    if name then
        for _,valid in ipairs(rs.getSides()) do if name:lower()==valid then return valid end end
    end
    error("Choose top, bottom, left, right, front or back",0)
end
local function show(name)
    print(name,"Input",rs.getAnalogInput(name),"Output",rs.getAnalogOutput(name))
    local mask=rs.getBundledInput(name)
    if mask~=0 then print("  Bundled",mask) end
end
local function probe()
    local active,wires={},{}
    for _,name in ipairs(rs.getSides()) do
        if rs.getInput(name) then active[#active+1]=name end
        local mask=rs.getBundledInput(name)
        if mask~=0 then wires[#wires+1]={name,mask} end
    end
    print("Redstone inputs: ")
    print(#active>0 and table.concat(active,", ").."." or "None.")
    if #wires==0 then return end
    print()
    print("Bundled inputs:")
    for _,entry in ipairs(wires) do
        local names={}
        for name,ink in pairs(colors) do
            if type(ink)=="number" and colors.test(entry[2],ink) then names[#names+1]=name end
        end
        table.sort(names)
        write(entry[1]..": ")
        for i,name in ipairs(names) do
            if i>1 then write(", ") end
            if term.isColour() then term.setTextColour(colors[name]) end
            write(name)
            if term.isColour() then term.setTextColour(colors.white) end
        end
        print(".")
    end
end
local function wire(name)
    local bit=colors[name] or colours[name]
    if type(bit)=="number" then return bit end
    printError("No such color")
end
local function output(name,bit,n)
    if not bit then rs.setAnalogOutput(name,n) return end
    local bits=rs.getBundledOutput(name)
    rs.setBundledOutput(name,n>0 and colors.combine(bits,bit) or colors.subtract(bits,bit))
end
local function set(name,colour,value)
    local bit
    if colour then
        bit=wire(colour)
        if not bit then return end
    end
    local level=tonumber(value)
    if value=="true" or value=="on" then level=15 end
    if value=="false" or value=="off" then level=0 end
    if level and level>=0 and level<=15 then output(name,bit,level)
    else print(bit and "Value must be boolean" or "Value must be boolean or 0-15") end
end
local function pulse(name)
    -- Plain pulses use a full period, including the final low interval.
    -- The optional wire form retains Glyph's existing high-time argument.
    local bit
    if args[3] and not tonumber(args[3]) then
        bit=wire(args[3])
        if not bit then return end
    end
    local start=bit and 4 or 3
    local count=tonumber(args[start]) or 1
    local period=tonumber(args[start+1]) or .5
    if bit then
        assert(count>=1 and count%1==0,"Choose a positive pulse count")
        assert(period>0 and period<math.huge,"Choose a positive pulse length in seconds")
    end
    local length=bit and period or period/2
    for i=1,count do
        output(name,bit,15)
        local ok,reason=pcall(sleep,length)
        output(name,bit,0)
        if not ok then error(reason,0) end
        if not bit or i<count then sleep(length) end
    end
end
if operation=="probe" then
    if args[2]=="all" then for _,name in ipairs(rs.getSides()) do show(name) end
    elseif args[2] then show(side(args[2]))
    else probe() end
elseif operation=="set" then
    set(side(args[2]),args[4] and args[3],args[4] or args[3])
elseif operation=="pulse" then
    pulse(side(args[2]))
elseif operation then
    local name=side(operation)
    if args[2] then set(name,nil,args[2]) end
    show(name)
else
    print("Usages:")
    print(arg[0].." probe")
    print(arg[0].." set <side> <value>")
    print(arg[0].." set <side> <color> <value>")
    print(arg[0].." pulse <side> <count> <period>")
end
