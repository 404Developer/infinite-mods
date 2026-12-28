-- Dawn Relay. Everything here, including tools and the map, is a story on the drive.
local rooms={
    {name="Glimmer Orchard",item="berry",hint="Sweet berries hang within reach."},
    {name="Ash Cut",item="coal",hint="A vein of coal runs through the cliff."},
    {name="Mist Gate",guard=true,item="lens",hint="A flint moth circles a glass lens."},
    {name="Star Spire",hint="The dead relay has three empty sockets."},
    {name="Timber Fold",item="wood",hint="A split tree leans over the old road."},
    {name="Cinder Camp",item="stone",hint="Loose stone surrounds a cold hearth."},
    {name="Echo Pit",dark=true,item="copper",hint="Copper glows in the lamplight."},
    {name="Cloud Stair",item="berry",hint="Berries grow above the fog."},
    {name="Creek Bed",item="stone",hint="Flat stones line the stream."},
    {name="Old Forge",hint="Wind sighs through a coiling press."},
    {name="Buried Sun",dark=true,item="sunstone",hint="A sunstone winks in the rock."},
    {name="Rain Garden",item="wood",hint="A willow tree drinks the rain."}
}
local exits={north=-4,east=1,south=4,west=-1}
local aliases={n="north",s="south",e="east",w="west",i="inventory",l="look",q="quit"}
local plan={planks={wood=1},pickaxe={planks=1,stone=1},sword={planks=1,stone=1},lamp={coal=1,planks=1},coil={copper=1}}
local file=".arcade/dawn"
local state
local function reset() state={room=6,bag={},health=5,moth=true,visits={},turn=0} end
local function names(items)
    local list={}
    for k,n in pairs(items) do if n>0 then list[#list+1]=k..(n>1 and " x"..n or "") end end
    table.sort(list)
    return #list>0 and table.concat(list,", ") or "empty"
end
local function has(item) return (state.bag[item] or 0)>0 end
local function add(item,n) state.bag[item]=(state.bag[item] or 0)+n end
local function header(title)
    local old=term.getTextColor() term.setTextColor(colors.cyan)
    print(title) term.setTextColor(old)
end
local function neighbour(dir)
    local index=state.room
    if dir=="east" and index%4==0 or dir=="west" and index%4==1 then return end
    local nextRoom=index+exits[dir]
    if rooms[nextRoom] then return nextRoom end
end
local function look()
    local room=rooms[state.room]
    state.visits[state.room]=true
    header(room.name.."  /  "..state.health.." hearts")
    if room.guard and not state.moth then print("The lens lies in the quiet grass.")
    else print(room.hint) end
    local paths={}
    for _,dir in ipairs({"north","east","south","west"}) do
        if neighbour(dir) then paths[#paths+1]=dir end
    end
    print("Exits",table.concat(paths," "))
end
local function help()
    print("Repair the Star Spire in the north-east.")
    print("Try west, punch tree, craft planks.")
    print("Take stone at camp. Craft pickaxe and sword.")
    print("Mine coal. Craft lamp for the dark pits.")
    print("Mine copper and sunstone. Craft coil at forge.")
    print("Fight the moth. Take lens. Repair relay.")
    print("Map, look, inventory, eat berry, save, load, quit.")
end
local function craft(item)
    local costs=plan[item]
    if not costs then print("Try planks, pickaxe, sword, lamp or coil.") return end
    if item=="coil" and state.room~=10 then print("Use the press at the Old Forge.") return end
    for k,n in pairs(costs) do
        if (state.bag[k] or 0)<n then print("Needs",names(costs)) return end
    end
    for k,n in pairs(costs) do add(k,-n) end
    add(item,item=="planks" and 4 or 1)
    print("Crafted",item)
end
local function take(item)
    if item=="tree" or item=="log" then item="wood" end
    local room=rooms[state.room]
    if not room.item or item and item~=room.item then print("Look for something else here.") return end
    item=room.item
    if room.guard and state.moth then print("The moth blocks your path.") return end
    if (item=="copper" or item=="sunstone" or item=="coal") and not has("pickaxe") then print("Craft a pickaxe.") return end
    if item=="lens" and has("lens") then print("You already carry the lens.") return end
    add(item,1) print("Collected",item)
end
local function natural(n)
    return type(n)=="number" and n>=0 and n%1==0
end
local function valid(saved)
    if type(saved)~="table" or not rooms[saved.room] or type(saved.bag)~="table" or
        type(saved.moth)~="boolean" or not natural(saved.turn) or type(saved.visits)~="table" or
        not natural(saved.health) or saved.health<1 or saved.health>5 then return false end
    for id,seen in pairs(saved.visits) do
        if not rooms[id] or seen~=true then return false end
    end
    for name,amount in pairs(saved.bag) do
        if type(name)~="string" or not natural(amount) then return false end
    end
    return true
end
local function restore()
    local f=fs.open(file,"r")
    if f then
        local text=f.readAll()
        f.close()
        local saved=text and textutils.unserialize(text)
        if valid(saved) then
            state=saved look() return
        end
    end
    print("No readable save.")
end
reset()
header("DAWN RELAY")
print("Bring light to the Star Spire. Type help.")
look()
local history={}
while true do
    write("> ")
    local command=read(nil,history)
    history[#history+1]=command
    if #history>40 then table.remove(history,1) end
    local verb,item=command:lower():match("^%s*(%a+)%s*(%a*)")
    if item=="" then item=nil end
    if verb=="go" or verb=="walk" then verb=item end
    verb=aliases[verb] or verb
    state.turn=state.turn+1
    if verb=="quit" or verb=="exit" then print("Camp closed.") break
    elseif verb=="look" then look()
    elseif verb=="inventory" then print("Carrying",names(state.bag))
    elseif verb=="map" then
        for r=0,2 do
            local row=""
            for x=1,4 do
                local i=r*4+x
                row=row..(i==state.room and "[@]" or i==4 and "[*]" or state.visits[i] and "[.]" or "[?]")
            end
            print(row)
        end
        print("@ you   * spire")
    elseif exits[verb] then
        local target=neighbour(verb)
        if not target then print("The island ends here.")
        elseif rooms[target].dark and not has("lamp") then print("Too dark. Bring a lamp.")
        else state.room=target look() end
    elseif verb=="take" or verb=="get" or verb=="mine" or verb=="punch" or verb=="chop" or verb=="dig" then take(item)
    elseif verb=="craft" or verb=="make" then craft(item)
    elseif verb=="fight" or verb=="attack" or verb=="hit" then
        if state.room~=3 or not state.moth then print("Only wind.")
        elseif has("sword") then state.moth=false print("The flint moth flies away.")
        else
            state.health=state.health-1 print("It stings. Bring a sword.")
            if state.health<=0 then state.room=6 state.health=5 print("You wake beside the hearth.") end
        end
    elseif verb=="eat" then
        if has("berry") then add("berry",-1) state.health=math.min(5,state.health+2) print(state.health,"hearts")
        else print("Find a berry in the orchard.") end
    elseif verb=="repair" or verb=="light" then
        if state.room~=4 then print("Travel to the Star Spire.")
        elseif has("sunstone") and has("coil") and has("lens") then
            header("The valley fills with dawn.")
            print("Relay restored in",state.turn,"turns.") break
        else print("Find a sunstone, coil and lens.") end
    elseif verb=="save" then
        local ok=pcall(fs.writeFile,file,textutils.serialize(state,{compact=true}))
        print(ok and "Saved." or "Could not save.")
    elseif verb=="load" then restore()
    elseif verb=="restart" then reset() look()
    else help() end
end
