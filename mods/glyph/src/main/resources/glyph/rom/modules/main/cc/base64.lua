local base64={}
local expect=require("cc.expect").expect
local function alphabet(alt)
    alt=alt or "+/"
    if #alt~=2 then error("alt_chars must be exactly two characters",3) end
    return "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"..alt
end
function base64.encode(data,alt)
    expect(1,data,"string") expect(2,alt,"string","nil")
    local chars=alphabet(alt)
    local function digit(n)
        local j=n%64+1
        return chars:sub(j,j)
    end
    local out={}
    for i=1,#data,3 do
        local a,b,c=data:byte(i,i+2)
        local n=a*65536+(b or 0)*256+(c or 0)
        out[#out+1]=digit(math.floor(n/262144))..digit(math.floor(n/4096))..
            (b and digit(math.floor(n/64)) or "=")..(c and digit(n) or "=")
    end
    return table.concat(out)
end
function base64.decode(data,alt)
    expect(1,data,"string") expect(2,alt,"string","nil")
    local chars,values=alphabet(alt),{}
    for i=1,64 do values[chars:byte(i)]=i-1 end
    local s=data:gsub("%s","")
    local out={}
    local invalid="input is not valid base64"
    if #s%4~=0 then return nil,invalid end
    for i=1,#s,4 do
        local a,b,c,d=s:byte(i,i+3)
        if not values[a] or not values[b] or c~=61 and not values[c] or d~=61 and not values[d]
            or c==61 and d~=61 or d==61 and i+3<#s then return nil,invalid end
        local n=values[a]*262144+values[b]*4096+(values[c] or 0)*64+(values[d] or 0)
        out[#out+1]=string.char(math.floor(n/65536),math.floor(n/256)%256,n%256):sub(1,c==61 and 1 or d==61 and 2 or 3)
    end
    return table.concat(out)
end
return base64
