if not turtle then printError("Requires a Turtle") return end
local slot,side=...
if slot=="left" or slot=="right" then slot,side=side,slot end
local index=slot and tonumber(slot) or not slot and side and turtle.getSelectedSlot()
if select("#",...)>2 or not index or index%1~=0 or index<1 or index>16 or side~="left" and side~="right" then
    print("Usage: "..arg[0].." <slot> <side>") return
end
turtle.select(index)
if turtle.getItemCount()==0 then print("Nothing to equip") return end
local ok=(side=="left" and turtle.equipLeft or turtle.equipRight)()
if not ok then print("Item not equippable")
elseif turtle.getItemCount()>0 then print("Items swapped")
else print("Item equipped") end
