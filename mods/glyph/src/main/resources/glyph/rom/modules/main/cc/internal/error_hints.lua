-- Bound both the number of candidates and the length of each spelling.
local function distance(a,b)
    local prev,row=nil,{[0]=0}
    for j=1,#b do row[j]=j end
    for i=1,#a do
        local nextRow={[0]=i}
        for j=1,#b do
            local cost=a:byte(i)==b:byte(j) and 0 or 1
            local n=math.min(row[j]+1,nextRow[j-1]+1,row[j-1]+cost)
            if i>1 and j>1 and a:byte(i)==b:byte(j-1) and a:byte(i-1)==b:byte(j) then
                n=math.min(n,prev[j-2]+1)
            end
            nextRow[j]=n
        end
        prev,row=row,nextRow
    end
    return row[#b]
end
local function candidates(word,options,list)
    if type(word)~="string" or #word<2 or #word>40 then return {} end
    local best,found,checked=#word>5 and 2 or 1,{},0
    local lower=word:lower()
    for k,v in next,options do
        local candidate=type(k)=="string" and k or (list and v)
        if type(candidate)=="string" and candidate~=word and math.abs(#candidate-#word)<=best then
            local n=distance(lower,candidate:lower())
            if n<best then found,best={},n end
            if n==best then found[candidate]=true end
        end
        checked=checked+1
        if checked>=512 then break end
    end
    local names={}
    for key in pairs(found) do names[#names+1]=key end
    table.sort(names)
    return names
end
local function closest(word,options) return candidates(word,options,true)[1] end
-- Look only at the failing program, while its variables still exist. Never
-- run the expression again or call a receiver's indexing metamethod.
local function snapshot(err)
    if type(err)~="string" or not err:find("a nil value",1,true) then return end
    local path,row=err:match("^(.-):(%d+):")
    if not path then return end
    for level=2,12 do
        local f=debug.getinfo(level,"Slf")
        if not f then break end
        if (f.source=="@"..path or f.source=="="..path) and f.currentline==tonumber(row) then
            local names={}
            for n=1,128 do
                local k,v=debug.getupvalue(f.func,n)
                if not k then break end
                names[k]=v==nil and true or v
            end
            for n=1,128 do
                local k,v=debug.getlocal(level,n)
                if not k then break end
                if k:sub(1,1)~="(" then names[k]=v==nil and true or v end
            end
            return names
        end
    end
end
local function handler(context)
    return function(err)
        local ok,scope=pcall(snapshot,err)
        if ok then context.scope=scope end
        return err
    end
end
local function variable(scope,key)
    if scope[key]~=nil then return scope[key] end
    if type(scope._ENV)=="table" then
        local own=rawget(scope._ENV,key)
        if own~=nil then return own end
    end
    return rawget(_G,key)
end
local function receiver(line,name,scope)
    local stop=line and line:find("[.:]%s*"..name.."%f[^%w_]")
    if not stop then return end
    local expr=line:sub(math.max(1,stop-256),stop-1)
    local keys={}
    for _=1,12 do
        local head,key=expr:match("^(.-)%[%s*([%w_]+)%s*%]%s*$")
        if head then
            key=tonumber(key) or variable(scope,key)
            if type(key)~="number" and type(key)~="string" then return end
        else
            head,key=expr:match([[^(.-)%[%s*["']([%w_]+)["']%s*%]%s*$]])
            if not head then head,key=expr:match("^(.-)%.%s*([%w_]+)%s*$") end
        end
        if not head then
            local root=expr:match("([%a_][%w_]*)%s*$")
            local value=root and variable(scope,root)
            for j=#keys,1,-1 do
                if type(value)~="table" then return end
                value=rawget(value,keys[j])
            end
            return value
        end
        keys[#keys+1]=key
        expr=head
    end
end
local function get_tip(err,thread,frame_offset,line,captured)
    if type(err)~="string" then return end
    local global=err:match("global '([%w_]+)'")
    local name=global or err:match("field '([%w_]+)'") or err:match("method '([%w_]+)'")
    if not name then return end
    local scope=captured or {}
    if not captured and type(thread)=="thread" and debug and debug.getlocal then
        for index=1,128 do
            local ok,key,value=pcall(debug.getlocal,thread,frame_offset or 0,index)
            if not ok or not key then break end
            if key:sub(1,1)~="(" then scope[key]=value==nil and true or value end
        end
    end
    local suggestions
    if global then
        suggestions=candidates(name,scope)
        if #suggestions==0 and type(scope._ENV)=="table" then suggestions=candidates(name,scope._ENV) end
        if #suggestions==0 then suggestions=candidates(name,_G) end
    else
        local target=receiver(line,name,scope)
        if type(target)~="table" then
            -- A failed coroutine may supply a field name without a source line.
            -- Collect public method names without invoking a table's metamethods.
            target={}
            for _,api in ipairs({redstone,term,fs,os,peripheral,textutils,math,string,table,colors,shell,rednet,gps}) do
                for key in next,api do if type(key)=="string" then target[key]=true end end
            end
        end
        suggestions=candidates(name,target)
    end
    if #suggestions==0 or #suggestions>3 then return end
    local last=table.remove(suggestions)
    local result=#suggestions==0 and last or table.concat(suggestions,", ").." or "..last
    return (line and "Did you mean " or "Did you mean: ")..result.."?"
end
return {get_tip=get_tip,closest=closest,handler=handler}
