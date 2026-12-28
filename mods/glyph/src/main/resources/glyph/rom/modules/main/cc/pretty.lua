local api={}
local expect=require("cc.expect").expect
local meta={__name="document"}
local function doc(kind,value,extra)
    if kind=="text" then return setmetatable({tag=kind,text=value,colour=extra},meta) end
    return setmetatable({tag=kind,value=value,extra=extra},meta)
end
api.empty,api.space=doc("text",""),doc("text"," ")
api.line,api.space_line=doc("break",""),doc("break"," ")
local function asDoc(v,index)
    if getmetatable(v)==meta then return v end
    if type(v)=="string" then return api.text(v) end
    error("bad argument #"..(index or 1).." (document expected, got "..type(v)..")",3)
end
function api.text(s,c)
    expect(1,s,"string") expect(2,c,"number","nil")
    if not c then
        if s=="" then return api.empty end
        if s==" " then return api.space end
    end
    if s=="\n" then return api.space_line end
    if not s:find("\n",1,true) then return doc("text",s,c) end
    local parts={}
    local start=1
    for i in s:gmatch("()\n") do
        if i>start then parts[#parts+1]=api.text(s:sub(start,i-1),c) end
        parts[#parts+1]=api.space_line
        start=i+1
    end
    if start<=#s then parts[#parts+1]=api.text(s:sub(start),c) end
    return doc("join",parts)
end
function api.concat(...)
    local n=select("#",...)
    if n==0 then return api.empty end
    local parts={}
    for i=1,n do parts[i]=asDoc(select(i,...),i) end
    if n==1 then return parts[1] end
    return doc("join",parts)
end
meta.__concat=api.concat
function api.nest(n,d)
    expect(1,n,"number")
    return doc("indent",asDoc(d,2),math.floor(n))
end
function api.group(d)
    d=asDoc(d)
    if d.tag=="text" or d.tag=="group" then return d end
    return doc("group",d)
end
local lengths=setmetatable({},{__mode="k"})
local function flat(d)
    if lengths[d] then return lengths[d] end
    local n=0
    if d.tag=="text" then n=#d.text
    elseif d.tag=="break" then n=#d.value
    elseif d.tag=="join" then
        for _,part in ipairs(d.value) do n=n+flat(part) end
    else n=flat(d.value) end
    lengths[d]=n
    return n
end
local function layout(d,width,ribbon,pos,emit)
    local lineLength=math.max(1,math.floor(width*(ribbon or .6)))
    local function put(s,c) emit(s,c) pos=pos+#s end
    local function visit(v,indent,one)
        if v.tag=="text" then put(v.text,v.colour)
        elseif v.tag=="join" then for _,p in ipairs(v.value) do visit(p,indent,one) end
        elseif v.tag=="indent" then visit(v.value,math.max(0,indent+v.extra),one)
        elseif v.tag=="group" then visit(v.value,indent,one or flat(v.value)<=math.min(width-pos,lineLength))
        elseif v.tag=="break" and one then put(v.value)
        else emit("\n"..(" "):rep(indent)) pos=indent end
    end
    visit(asDoc(d),0,false)
end
function api.render(d,width,ribbon)
    local out={}
    layout(d,width or math.huge,ribbon,0,function(s) out[#out+1]=s end)
    return table.concat(out)
end
meta.__tostring=api.render
function api.write(d,ribbon)
    local c=term.getTextColor()
    layout(d,term.getSize(),ribbon,term.getCursorPos()-1,function(s,ink)
        term.setTextColor(ink or c)
        write(s)
    end)
    term.setTextColor(c)
end
function api.print(d,ribbon) api.write(d,ribbon) print() end
local keywords={}
for name in ("and break do else elseif end false for function goto if in local nil not or repeat return then true until while"):gmatch("%S+") do
    keywords[name]=true
end
local signature=_GLYPH_SIGNATURE
function api.pretty(value,options)
    options=options or {}
    local seen={}
    local function format(v)
        local k=type(v)
        if k=="string" then
            local text=string.format("%q",v):gsub("\\\n","\\n")
            return api.text(text,colors.red)
        end
        if k=="function" and signature then
            local where=options.function_source and signature(v,true)
            local name=where and "function<"..where..">" or tostring(v)
            local args=options.function_args and signature(v,false)
            return api.text(name..(args or ""),colors.lightBlue)
        end
        if k~="table" or (getmetatable(v) and type(getmetatable(v))=="table" and getmetatable(v).__tostring) then
            return api.text(tostring(v),k=="number" and colors.magenta or colors.lightBlue)
        end
        if seen[v] then return api.text("<cycle>",colors.gray) end
        seen[v]=true
        local keys={}
        local length=rawlen(v)
        for key in pairs(v) do
            if type(key)~="number" or key%1~=0 or key<1 or key>length then keys[#keys+1]=key end
        end
        table.sort(keys,function(a,b)
            if type(a)~=type(b) then return type(a)<type(b) end
            if type(a)=="number" then return a<b end
            return tostring(a)<tostring(b)
        end)
        local parts={}
        for i=1,length do
            if i>1 then parts[#parts+1]=api.text(",")..api.space_line end
            parts[#parts+1]=format(v[i])
        end
        for _,key in ipairs(keys) do
            if #parts>0 then parts[#parts+1]=api.text(",")..api.space_line end
            if type(key)=="string" and not keywords[key] and key:match("^[%a_][%w_]*$") then parts[#parts+1]=api.text(key.." = ")
            else parts[#parts+1]=api.concat("[",format(key),"] = ") end
            parts[#parts+1]=format(v[key])
        end
        seen[v]=nil
        if #parts==0 then return api.text("{}") end
        return api.group(api.concat("{",api.nest(2,api.space_line..doc("join",parts)),api.space_line,"}"))
    end
    return format(value)
end
function api.pretty_print(v,opts,ribbon) return api.print(api.pretty(v,opts),ribbon) end
return api
