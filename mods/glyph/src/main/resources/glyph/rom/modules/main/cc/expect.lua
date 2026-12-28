local function mismatch(value,...)
    local actual=type(value)
    local allowed={}
    for i=1,select("#",...) do
        local wanted=select(i,...)
        if actual==wanted then return end
        if wanted~="nil" then allowed[#allowed+1]=wanted end
    end
    local mt=getmetatable(value)
    if type(mt)=="table" and type(mt.__name)=="string" then actual=mt.__name end
    local last=table.remove(allowed) or "nil"
    local expected=#allowed>0 and table.concat(allowed,", ").." or "..last or last
    return " ("..expected.." expected, got "..actual..")"
end
local callerName=_GLYPH_CALLER
local function expect(n,value,...)
    local reason=mismatch(value,...)
    if reason then
        local name=callerName and callerName()
        error("bad argument #"..n..(name and " to '"..name.."'" or "")..reason,3)
    end
    return value
end
local function field(t,key,...)
    expect(1,t,"table")
    expect(2,key,"string")
    local reason=mismatch(t[key],...)
    if reason then
        if t[key]==nil then error("field '"..key.."' missing from table",2) end
        error("bad field '"..key.."'"..reason,2)
    end
    return t[key]
end
local function range(n,min,max)
    expect(1,n,"number") expect(2,min,"number","nil") expect(3,max,"number","nil")
    min,max=min or -math.huge,max or math.huge
    if min>max then error("min must be less than or equal to max",2) end
    if n~=n or n<min or n>max then
        error("number outside of range (expected "..n.." to be within "..min.." and "..max..")",3)
    end
    return n
end
return setmetatable({expect=expect,field=field,range=range},{__call=function(_,...) return expect(...) end})
