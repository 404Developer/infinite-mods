if not turtle then printError("Requires a Turtle") return end
local side,slot=...
if select("#",...)>2 or side~="left" and side~="right" then
    print("Usage: "..arg[0].." <side>") return
end
if slot==nil then
    -- The command selects the first empty slot even when the mount was
    -- already bare. With full Cargo a matching stack may still have room.
    for i=1,16 do
        if turtle.getItemCount(i)==0 then turtle.select(i) break end
    end
elseif slot~="selected" then
    local n=tonumber(slot)
    if not n or n%1~=0 or n<1 or n>16 then print("Choose a slot from 1 to 16") return end
    turtle.select(n)
end
local remove=side=="left" and turtle.unequipLeft or turtle.unequipRight
if remove then
    local ok,why=remove()
    if ok then print("Item unequipped")
    elseif why=="No upgrade equipped" then print("Nothing to unequip")
    else print("No space to unequip item") end
    return
end
for i=1,16 do
    if turtle.getItemCount(i)==0 then
        turtle.select(i)
        local swap=side=="left" and turtle.equipLeft or turtle.equipRight
        swap()
        print(turtle.getItemCount()>0 and "Item unequipped" or "Nothing to unequip")
        return
    end
end
print("No space to unequip item")
