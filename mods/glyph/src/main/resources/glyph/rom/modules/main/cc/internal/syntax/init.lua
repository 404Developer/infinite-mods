local parser=require("cc.internal.syntax.parser")
local lex=require("cc.internal.syntax.lexer").lex_one
local errors=require("cc.internal.syntax.errors")
local render=require("cc.internal.error_printer")
local function inspect(input,err,start)
    local line=tonumber(err:match(":(%d+):")) or 1
    local offset=1
    for i=2,line do offset=(input:find("\n",offset,true) or #input)+1 end
    local source=input:match("^[^\n]*",offset) or ""
    -- Bound extra work on malformed files. Keep the original VM diagnostic
    -- if an unusually large program cannot be scanned interactively.
    if #input<=65536 then
        local issue,pos,starts=nil,1,{1}
        local function location(byte)
            local low,high=1,#starts
            while low<high do
                local mid=math.ceil((low+high)/2)
                if starts[mid]<=byte then low=mid else high=mid-1 end
            end
            return low,byte-starts[low]+1,starts[low]
        end
        local function report(message)
            if issue then return end
            local spans={}
            for _,entry in ipairs(message) do
                if type(entry)=="table" and entry.tag=="annotate" then
                    local row,col,from=location(entry.start_pos)
                    local text=input:match("^[^\r\n]*",from)
                    spans[#spans+1]={source=text,line=row,column=col,label=entry.msg,
                        length=math.max(1,math.min(#text-col+1,entry.end_pos-entry.start_pos+1))}
                end
            end
            if #spans>0 then
                issue={source=spans[1].source,line=spans[1].line,column=spans[1].column,
                    length=spans[1].length,hint=message.hint,code=message.code,spans=spans}
            end
        end
        local context={report=report,get_pos=location,line=function(n) starts[#starts+1]=n end}
        parser.parse(context,function()
            if issue then return parser.tokens.ERROR end
            local token,a,b,name=lex(context,input,pos)
            if not token then return parser.tokens.EOF,#input+1,#input+1 end
            pos=b+1
            return token,a,b,name
        end,start)
        if issue then return issue end
    end
    local token=err:match("near '(.+)'")
    local at=token and source:find(token,1,true) or #source+1
    local code
    if token=="=" and (err:find("'then'",1,true) or err:find("'do'",1,true)) then code="use_double_equals"
    elseif err:find("'then' expected",1,true) then code="expected_then"
    elseif err:find("'end' expected",1,true) then code="expected_end"
    elseif token=="end" then code="unexpected_end"
    elseif err:find("')' expected",1,true) or err:find("']' expected",1,true) then code="unclosed_brackets"
    elseif err:find("<name> expected",1,true) then code="expected_var" end
    return {line=line,source=source,column=at,hint=code and errors[code](at,at,at).hint}
end
local function parse(input,start)
    local ok,err=parser.compile(input,start)
    if not ok then
        local message=inspect(input,err,start)
        message.text=err
        render({},message)
    end
    return ok
end
return {inspect=inspect,parse_program=function(input) return parse(input,parser.program) end,
    parse_repl=function(input) return parse(input,parser.repl_exprs) end}
