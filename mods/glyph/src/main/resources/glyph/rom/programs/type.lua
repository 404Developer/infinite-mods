if not (...) then print("Usage: type <path>") return end
local path=shell.resolve((...))
if not fs.exists(path) then print("No such path")
else print(fs.isDir(path) and "directory" or "file") end
