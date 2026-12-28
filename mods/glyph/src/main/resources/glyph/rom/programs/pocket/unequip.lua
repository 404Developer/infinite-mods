if not pocket then printError("Requires a Pocket Computer") return end
local ok,reason=pocket.unequipBack()
if ok then print("Item unequipped") else printError(reason or "Nothing to remove.") end
