-- Validate the complete selection before creating the first destination.
return function(files,create)
    if files.getFiles then files=files.getFiles() end
    local entries,names,existing={},{},{}
    local cancelled=false
    local ok,reason=pcall(function()
        for _,f in ipairs(files) do
            local name=f.getName()
            assert(name~="" and name~=".." and name==fs.getName(name) and not name:find("%c"),"Choose a file name without folders")
            local path=shell.resolve(name)
            assert(not names[path],"Duplicate file: "..path)
            assert(not fs.isDir(path),name.." is already a directory.")
            assert(not fs.isReadOnly(path),"Read-only destination")
            local overwrite=fs.exists(path)
            if overwrite then existing[#existing+1]=name end
            names[path]=true
            local bytes
            if f.readAll then bytes=assert(f.readAll())
            else
                local parts,length={},0
                while true do
                    local piece=f.read(8192)
                    if not piece or piece=="" then break end
                    if type(piece)=="number" then piece=string.char(piece) end
                    length=length+#piece
                    assert(length<=fs.getCapacity(path),"File too large")
                    parts[#parts+1]=piece
                end
                bytes=table.concat(parts)
            end
            entries[#entries+1]={path=path,bytes=bytes,overwrite=overwrite}
        end
        if #existing>0 then
            table.sort(existing)
            printError("Replace existing files")
            textutils.pagedTabulate(colors.cyan,existing)
            local complete=require("cc.completion").choice
            while true do
                write("Overwrite? (yes/no) ")
                local answer=read(nil,nil,function(t) return complete(t,{"yes","no"}) end)
                answer=answer and answer:lower()
                if not answer or answer=="no" or answer=="n" then cancelled=true return end
                if answer=="" or answer=="yes" or answer=="y" then break end
            end
        end
        for _,entry in ipairs(entries) do
            if create then create(entry.path,entry.bytes,entry.overwrite)
            else
                local out=assert(fs.open(entry.path,"wb"))
                out.write(entry.bytes)
                out.close()
            end
        end
    end)
    for _,f in ipairs(files) do pcall(f.close) end
    if not ok then return nil,reason end
    if cancelled then return nil end
    return true
end
