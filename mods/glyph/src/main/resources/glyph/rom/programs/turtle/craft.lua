if not turtle then printError("Requires a Turtle") return end
if not turtle.craft then print("Requires a Crafty Turtle") return end
local limit,recipe=...
local n=limit=="all" and "all" or tonumber(limit)
if not n or n~="all" and (n<0 or n%1~=0 or n>64) then
    print("Usage: "..arg[0].." all|<number>") return
end
local ok,why=turtle.craft(n,recipe)
if n==0 then print(ok and "Recipe available" or why or "No matching recipe") return end
local made=0
if ok then
    if turtle.getLastCraftCount then made=turtle.getLastCraftCount()
    elseif n=="all" then made=turtle.getItemCount(turtle.getSelectedSlot())
    else made=n end
end
if made==0 then print("No items crafted")
elseif made==1 then print("1 item crafted")
else print(made.." items crafted") end
