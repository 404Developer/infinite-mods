local paths={...}
assert(#paths>0,"Use cat <file>")
for _,name in ipairs(paths) do
    local file=assert(fs.open(shell.resolve(name),"r"))
    local contents=file.readAll()
    file.close()
    print(contents)
end
