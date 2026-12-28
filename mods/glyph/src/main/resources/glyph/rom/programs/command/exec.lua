if not commands then printError("Requires a Command Computer.") return end
local parts={...}
if #parts==0 then printError("Usage: "..arg[0].." <command>") return end
parts[1]=parts[1]:lower()
local ok,lines=commands.exec(table.concat(parts," "))
if ok then
    if term.isColour() then term.setTextColour(colors.green) end
    print("Success")
    term.setTextColour(colors.white)
else printError("Failed") end
for _,line in ipairs(lines) do print(line) end
