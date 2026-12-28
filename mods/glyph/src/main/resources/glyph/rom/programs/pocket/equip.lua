if not pocket then printError("Requires a Pocket Computer") return end
local ok,reason=pocket.equipBack(...)
if ok then print("Item equipped") else printError(reason or "Cannot equip this item.") end
