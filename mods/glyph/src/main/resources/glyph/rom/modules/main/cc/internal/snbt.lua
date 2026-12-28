-- Text tags for command arguments and table data. Values are never evaluated as Lua.
local sizes={b=8,s=16,i=32,l=64}
local escapes={["\\"]="\\",["'"]="'",['"']='"',b="\b",f="\f",s=" ",n="\n",r="\r",t="\t"}
local function malformed(at,why)
    error("Malformed SNBT at position "..at..": "..why..".",0)
end
local function number(atom,pos,required)
    local sign,rest=atom:lower():match("^([%+%-]?)(.*)$")
    local base=rest:sub(1,2)=="0x" and 16 or (rest:sub(1,2)=="0b" and #rest>2) and 2 or 10
    local start=base==10 and 1 or 3
    if base==10 and rest:sub(1,1)=="0" and rest:sub(2,2):match("[%d_+%-]") then
        malformed(pos,"Leading zero not allowed")
    end
    local i=start
    local function digits(pattern)
        local part=rest:match("^["..pattern.."_]*",i)
        if part:sub(1,1)=="_" or part:sub(-1)=="_" then malformed(pos,"Underscores only allowed between digits") end
        i=i+#part
        return #part
    end
    local count=digits(base==16 and "%x" or base==2 and "01" or "%d")
    local float=false
    if base==10 and rest:sub(i,i)=="." then
        float=true i=i+1
        count=count+digits("%d")
    end
    if count==0 then malformed(pos,"Malformed number") end
    if base==10 and rest:sub(i,i)=="e" then
        float=true i=i+1
        if rest:sub(i,i):match("[+-]") then i=i+1 end
        if digits("%d")==0 then malformed(pos,"Malformed number") end
    end
    local raw=rest:sub(start,i-1):gsub("_","")
    local n=base==10 and tonumber(raw) or tonumber(raw,base)
    if not n or math.abs(n)==math.huge then malformed(pos,"Malformed number") end
    if sign=="-" then n=-n end
    local signed,kind=rest:match("^([su])([bsil])",i)
    if signed then i=i+2
    else
        kind=rest:match("^([bsilfd])",i)
        if kind then i=i+1 end
    end
    if i<=#rest then
        local at=pos+#sign+i-1
        malformed(at,'Unexpected trailing character "'..atom:sub(at-pos+1,at-pos+1)..'"')
    end
    if required and (kind and kind~=required or float) then malformed(pos,"Invalid integer type in array") end
    local bits=sizes[kind or required]
    if bits then
        if float then malformed(pos,"Malformed number") end
        local top=2^bits
        if signed=="u" then
            if n<0 or n>=top then malformed(pos,"Integer not in range: "..n) end
            if n>=top/2 then n=n-top end
        elseif n< -top/2 or n>=top/2 then malformed(pos,"Integer not in range: "..n) end
    end
    return n
end
local function decode(source,options)
    local i=1
    local function peek()
        i=source:match("^%s*()",i)
        if i>#source then malformed(i,"Unexpected end of input") end
        return source:sub(i,i)
    end
    local function take(c)
        if peek()~=c then return false end
        i=i+1
        return true
    end
    local function bare()
        local word=source:match("^[%w+%._%-]+",i)
        if word then i=i+#word end
        return word
    end
    local function quoted(quote)
        i=i+1
        local out={}
        while true do
            local at=source:find("["..quote.."\\]",i)
            if not at then malformed(i,"Unterminated string") end
            out[#out+1]=source:sub(i,at-1)
            i=at+1
            if source:sub(at,at)==quote then return table.concat(out) end
            local code=source:sub(i,i)
            i=i+1
            local width=code=="U" and 8 or code=="u" and 4 or code=="x" and 2
            if width then
                local hex=source:sub(i,i+width-1)
                local point=#hex==width and hex:match("^%x+$") and tonumber(hex,16)
                if not point or point>0x10ffff or point>=0xd800 and point<0xe000 then malformed(i,"Invalid escape") end
                out[#out+1]=utf8.char(point)
                i=i+width
            elseif escapes[code] then out[#out+1]=escapes[code]
            else malformed(i-1,"Invalid escape") end
        end
    end
    local function value(depth,required)
        if depth>64 then malformed(i,"Tag is too deeply nested") end
        local ch=peek()
        local pos=i
        if required and not ch:match("[+%-%d]") then malformed(pos,"Expected integer") end
        if ch=='"' or ch=="'" then return quoted(ch) end
        if ch=="{" or ch=="[" then
            i=i+1
            local object=ch=="{"
            local close=object and "}" or "]"
            local target={}
            local kind
            if not object then
                local tag,nextPos=source:match("^%s*([BILbil])%s*;()",i)
                if tag then kind=tag:lower() i=nextPos end
            end
            if take(close) then
                if not object and not kind and options.parse_empty_array~=false then return textutils.empty_json_array end
                return target
            end
            repeat
                local key=#target+1
                if object then
                    local start=peek()
                    if start=='"' or start=="'" then key=quoted(start) else key=bare() end
                    if not key then malformed(i,"Expected object key") end
                    if not take(":") then malformed(i,"Expected a colon") end
                end
                target[key]=value(depth+1,kind)
                if take(close) then return target end
                if not take(",") then malformed(i,"Expected a comma") end
            until take(close)
            return target
        end
        local atom=bare()
        if not atom then malformed(pos,"Expected value") end
        if atom=="true" then return true end
        if atom=="false" then return false end
        if required or atom:match("^[%+%-]?%d") or atom:match("^[%+%-]?%.%d") then return number(atom,pos,required) end
        return atom
    end
    local result=value(0)
    i=source:match("^%s*()",i)
    if i<=#source then malformed(i,'Unexpected trailing character "'..source:sub(i,i)..'"') end
    return result
end
return {parse=function(source,options)
    local ok,result=pcall(decode,source,options or {})
    if ok then return result end
    return nil,result
end}
