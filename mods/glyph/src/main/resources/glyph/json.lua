-- JSON is data, including when it came from a radio or removable disk.
local systemModule
do
    local tags
    local null,array={},setmetatable({},{__newindex=function() error("attempt to mutate textutils.empty_json_array",2) end})
    textutils.json_null,textutils.empty_json_array=null,array
    local escapes={['"']='\\"',['\\']='\\\\',['\n']='\\n',['\t']='\\t',['\r']='\\r',['\b']='\\b',['\f']='\\f'}
    local function quoted(s,options)
        local function escape(cp)
            if cp>65535 then
                cp=cp-65536
                return string.format("\\u%04X\\u%04X",55296+math.floor(cp/1024),56320+cp%1024)
            end
            if cp<128 and escapes[string.char(cp)] then return escapes[string.char(cp)] end
            if cp>=32 and cp<=126 then return string.char(cp) end
            return string.format("\\u%04X",cp)
        end
        if options.unicode_strings and s:find("[\128-\255]") then
            local parts={}
            for _,code in utf8.codes(s) do parts[#parts+1]=escape(code) end
            return '"'..table.concat(parts)..'"'
        end
        return '"'..s:gsub('[%z\1-\31\127-\255\\"]',function(c) return escape(c:byte()) end)..'"'
    end
    local function encodeJSON(value,seen,depth,options)
        local kind=type(value)
        if value==nil or value==null then return "null" end
        if value==array then return "[]" end
        if kind=="string" then return quoted(value,options) end
        if kind=="boolean" then return tostring(value) end
        if kind=="number" then
            assert(math.abs(value)<math.huge,"Expected a finite number")
            return tostring(value)
        end
        assert(kind=="table","Unsupported JSON value")
        if seen[value] then error("Cannot serialize table with recursive entries",0) end
        if seen[value]==false and not options.allow_repetitions then error("Cannot serialize table with repeated entries",0) end
        assert(depth<=64,"JSON is too deeply nested")
        seen[value]=true
        local entries,max,indexed={},0,true
        for k in next,value do
            if type(k)~="number" then indexed=false break end
            if k>=1 and k%1==0 then max=math.max(max,k) end
        end
        local result
        if indexed and max>0 then
            assert(max<=200000,"JSON array too large")
            for i=1,max do entries[i]=encodeJSON(rawget(value,i),seen,depth+1,options) end
            result="["..table.concat(entries,",").."]"
        else
            for k,v in next,value do
                if type(k)=="string" then
                    local key=options.nbt_style and k:match("^[%w_.%+%-]+$") or quoted(k,options)
                    entries[#entries+1]=key..":"..encodeJSON(v,seen,depth+1,options)
                end
            end
            table.sort(entries)
            result="{"..table.concat(entries,",").."}"
        end
        seen[value]=false
        return result
    end
    function textutils.serializeJSON(value,options)
        local kind=type(value)
        if kind~="table" and kind~="string" and kind~="number" and kind~="boolean" then
            error("bad argument #1 (table, string, number or boolean expected, got "..kind..")",2)
        end
        if options~=nil then checkArg(2,options,"table","boolean") end
        if type(options)=="boolean" then options={nbt_style=options} end
        return encodeJSON(value,{},0,options or {})
    end
    textutils.serialiseJSON=textutils.serializeJSON
    local function parseJSON(s,options)
        local i=1
        local function space() i=s:match("^[ \n\r\t]*()",i) end
        local function take(c)
            space()
            if s:sub(i,i+#c-1)==c then i=i+#c return true end
        end
        local function need(c) assert(take(c),"Expected "..c.." at byte "..i) end
        local function code()
            local v=assert(s:match("^%x%x%x%x",i),"Invalid Unicode escape")
            i=i+4
            return tonumber(v,16)
        end
        local function str()
            space()
            local quote=s:sub(i,i)
            assert(quote=='"',"Expected a quoted string")
            i=i+1
            local parts={}
            while i<=#s do
                local k=assert(s:find('[%z\1-\31\\'..quote..']',i),"Missing closing quote")
                parts[#parts+1]=s:sub(i,k-1)
                local c=s:sub(k,k)
                if c==quote then i=k+1 return table.concat(parts) end
                assert(c=="\\","Unexpected control character")
                c=s:sub(k+1,k+1)
                i=k+2
                if c=="u" then
                    local n=code()
                    if n>=0xd800 and n<0xdc00 then
                        assert(s:sub(i,i+1)=="\\u","Missing low surrogate")
                        i=i+2
                        local low=code()
                        assert(low>=0xdc00 and low<0xe000,"Bad low surrogate")
                        n=0x10000+(n-0xd800)*1024+(low-0xdc00)
                    end
                    assert(n<0xd800 or n>=0xe000,"Bad surrogate")
                    parts[#parts+1]=utf8.char(n)
                else
                    local special={['"']='"',['\\']='\\',['/']='/',n='\n',r='\r',t='\t',b='\b',f='\f'}
                    parts[#parts+1]=assert(c==quote and c or special[c],"Invalid escape")
                end
            end
            error("Unterminated string")
        end
        local function value(depth)
            assert(depth<=64,"JSON is too deeply nested")
            if take("{") then
                local object={}
                if take("}") then return object end
                repeat
                    space()
                    local key=str()
                    need(":")
                    object[key]=value(depth+1)
                until not take(",")
                need("}")
                return object
            elseif take("[") then
                if take("]") then return options.parse_empty_array==false and {} or array end
                local list,n={},1
                repeat list[n]=value(depth+1) n=n+1 until not take(",")
                need("]")
                return list
            elseif take("true") then return true
            elseif take("false") then return false
            elseif take("null") then return options.parse_null and null or nil
            elseif s:sub(i,i)=='"' then return str() end
            local start=i
            local function digits() i=assert(s:match("^%d+()",i),"Expected digit at byte "..i) end
            if s:sub(i,i)=="-" then i=i+1 end
            if s:sub(i,i)=="0" then i=i+1 else digits() end
            if s:sub(i,i)=="." then i=i+1 digits() end
            if s:match("^[Ee]",i) then i=s:match("^[Ee][+-]?()",i) digits() end
            return assert(tonumber(s:sub(start,i-1)))
        end
        local v=value(0)
        space()
        assert(i>#s,"Extra input at byte "..i)
        return v
    end
    function textutils.unserializeJSON(s,options)
        checkArg(1,s,"string")
        if options~=nil then checkArg(2,options,"table") end
        if options and options.nbt_style then
            tags=tags or systemModule("cc.internal.snbt")
            return tags.parse(s,options)
        end
        local ok,v=pcall(parseJSON,s,options or {})
        if ok then return v end
        return nil,v
    end
    textutils.unserialiseJSON=textutils.unserializeJSON
    function textutils.urlEncode(s)
        checkArg(1,s,"string")
        return (s:gsub("\n","\r\n"):gsub("[\128-\255]",function(c) return utf8.char(c:byte()) end):gsub("[^%w_%.%- ]",function(c)
            return string.format("%%%02X",c:byte())
        end):gsub(" ","+"))
    end
end
