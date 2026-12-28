local nft={}
local expect=require("cc.expect").expect
function nft.parse(bytes)
    expect(1,bytes,"string")
    if bytes=="" then return {} end
    local image={}
    for line in (bytes:gsub("\r\n","\n"):gsub("\n$","").."\n"):gmatch("(.-)\n") do
        local ink,paper="0","f"
        local row,fg,bg={},{},{}
        local at=1
        while at<=#line do
            local c=line:sub(at,at)
            if c=="\30" or c=="\31" then
                local colour=line:sub(at+1,at+1):lower()
                if colour:match("%x") then
                    if c=="\30" then paper=colour else ink=colour end
                end
                at=at+2
            else
                row[#row+1],fg[#fg+1],bg[#bg+1]=c,ink,paper
                at=at+1
            end
        end
        image[#image+1]={text=table.concat(row),foreground=table.concat(fg),background=table.concat(bg)}
    end
    return image
end
function nft.load(path)
    expect(1,path,"string")
    local f,err=fs.open(path,"rb")
    if not f then return nil,err end
    local text=f.readAll() f.close()
    return nft.parse(text)
end
function nft.draw(image,x,y,screen)
    expect(1,image,"table") expect(2,x,"number") expect(3,y,"number") expect(4,screen,"table","nil")
    screen=screen or term
    for i,strip in ipairs(image) do
        screen.setCursorPos(x,y+i-1)
        screen.blit(strip.text or strip[1],strip.foreground or strip[2],strip.background or strip[3])
    end
end
return nft
