if not turtle then printError("Requires a Turtle") return end
local param,extra=...
local selected=param=="--selected"
if selected then param,extra=select(2,...) end
if extra then print("Usage: "..arg[0].." [number]") return end
local count=param=="all" and math.huge or tonumber(param or 1)
if not count or count<0 or count~=math.huge and count%1~=0 then
    print('Invalid limit, expected a number or "all"') return
end
local _,level,full=require("glyph.fuel")(count,not selected)
print("Fuel level is "..level)
if full then print("Fuel limit reached") end
