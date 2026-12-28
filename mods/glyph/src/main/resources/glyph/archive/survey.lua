-- Ask the workshop what is connected.
local names=peripheral.getNames()
table.sort(names)
print("Workshop survey")
for _,name in ipairs(names) do
    local types={peripheral.getType(name)}
    print(name.."  "..table.concat(types,", "))
end
print(#names..(#names==1 and " device" or " devices"))
