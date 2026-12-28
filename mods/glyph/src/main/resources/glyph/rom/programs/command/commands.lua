if not commands then printError("Requires a Command Computer.") return end
local names=commands.list()
table.sort(names)
if term.isColour() then term.setTextColour(colors.green) end
print("Available commands:")
term.setTextColour(colors.white)
textutils.pagedTabulate(names)
