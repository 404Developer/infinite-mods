local checkArg=dofile('rom/modules/main/cc/expect.lua').expect
local vector={}
local v={}
v.__index=v
function vector.new(x,y,z) return setmetatable({x=tonumber(x) or 0,y=tonumber(y) or 0,z=tonumber(z) or 0},v) end
local function vectorArg(i,x)
    if getmetatable(x)~=v then error("bad argument #"..i.." (vector expected, got "..type(x)..")",3) end
end
function v:add(b)
    vectorArg(1,self) vectorArg(2,b)
    return vector.new(self.x+b.x,self.y+b.y,self.z+b.z)
end
function v:sub(b)
    vectorArg(1,self) vectorArg(2,b)
    return vector.new(self.x-b.x,self.y-b.y,self.z-b.z)
end
function v:mul(n)
    vectorArg(1,self) checkArg(2,n,"number")
    return vector.new(self.x*n,self.y*n,self.z*n)
end
function v:div(n)
    vectorArg(1,self) checkArg(2,n,"number")
    return self:mul(1/n)
end
function v:unm()
    vectorArg(1,self)
    return vector.new(-self.x,-self.y,-self.z)
end
function v:dot(b)
    vectorArg(1,self) vectorArg(2,b)
    return self.x*b.x+self.y*b.y+self.z*b.z
end
function v:cross(b)
    vectorArg(1,self) vectorArg(2,b)
    return vector.new(self.y*b.z-self.z*b.y,self.z*b.x-self.x*b.z,self.x*b.y-self.y*b.x)
end
function v:length()
    vectorArg(1,self)
    return math.sqrt(self:dot(self))
end
function v:normalize() return self:div(self:length()) end
v.normalise=v.normalize
function v:round(tolerance)
    local step=tolerance or 1
    local function r(x) return math.floor(x/step+.5)*step end
    return vector.new(r(self.x),r(self.y),r(self.z))
end
function v:equals(b) return self.x==b.x and self.y==b.y and self.z==b.z end
function v:tostring() return self.x..","..self.y..","..self.z end
v.__add,v.__sub,v.__div,v.__eq,v.__tostring=v.add,v.sub,v.div,v.equals,v.tostring
v.__mul=function(a,b) if type(a)=="number" then return b:mul(a) end return a:mul(b) end
v.__unm=v.unm
_ENV.new=vector.new
return vector
