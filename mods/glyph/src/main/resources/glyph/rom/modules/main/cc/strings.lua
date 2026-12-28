local strings={}
local check=require("cc.expect")
function strings.ensure_width(s,n)
    check.expect(1,s,"string") check.expect(2,n,"number")
    n=math.floor(n)
    assert(n>=0,"Expected a nonnegative width")
    return s:sub(1,n)..(" "):rep(math.max(0,n-#s))
end
function strings.split(s,sep,plain,limit)
    check.expect(1,s,"string") check.expect(2,sep,"string")
    check.expect(3,plain,"boolean","nil") check.expect(4,limit,"number","nil")
    if #sep==0 then error("separator is empty",2) end
    local fields,at={},1
    while not limit or #fields+1<limit do
        local a,b=s:find(sep,at,plain)
        if not a then break end
        if b<a then error("separator is empty",2) end
        fields[#fields+1]=s:sub(at,a-1)
        at=b+1
    end
    fields[#fields+1]=s:sub(at)
    return fields
end
function strings.wrap(text,width)
    check.expect(1,text,"string") check.expect(2,width,"number","nil")
    width=math.floor(check.range(width or term.getSize(),1))
    local lines={}
    for _,line in ipairs(strings.split(text,"\n",true)) do
        while #line>width do
            local space=line:sub(1,width+1):match(".*()%s")
            local cut=math.min(space or width,width)
            lines[#lines+1]=line:sub(1,cut)
            line=line:sub(cut+1):gsub("^ ","")
        end
        lines[#lines+1]=line
    end
    return lines
end
return strings
