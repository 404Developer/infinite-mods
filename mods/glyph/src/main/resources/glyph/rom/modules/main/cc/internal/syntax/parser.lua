-- Keep grammar acceptance in sync with the VM. A token stream can be validated
-- without executing it or granting the resulting chunk a program environment.
local tokens,symbols,spelling={},{},{}
local function add(name,text,placeholder)
    local i=#spelling+1
    tokens[name]=i
    if text then symbols[text]=i end
    spelling[i]=text or placeholder or ""
end
for word in ("and break do else elseif end false for function if in local nil not or repeat return then true until while"):gmatch("%S+") do
    add(word:upper(),word)
end
for entry in ("ADD+ CBRACE} COLON: COMMA, CONCAT.. CPAREN) CSQUARE] DIV/ DOT. DOTS... DOUBLE_COLON:: EQ== EQUALS= GT> GE>= LE<= LT< LEN# MOD% MUL* NE~= OBRACE{ OPAREN( OSQUARE[ POW^ SEMICOLON; SUB-"):gmatch("%S+") do
    local name,text=entry:match("^([%u_]+)(.*)$")
    add(name,text)
end
add("IDENT",nil,"x") add("STRING",nil,"''") add("NUMBER",nil,"0")
-- Token readers skip COMMENT and all following diagnostic tokens.
add("GOTO","goto")
add("EOF",nil,"end of file") add("COMMENT") add("ERROR")
local function compile(input,start)
    local f,err=load(input,"=input","t",{})
    if not f and start==2 then f=load("return "..input,"=input","t",{}) end
    return f~=nil,err
end
-- The VM is authoritative for valid source. This diagnostic walk keeps
-- byte ranges for incomplete constructs which a compiler error cannot show.
local errors=require("cc.internal.syntax.errors")
local mark=errors.mark
local unary={["not"]=true,["-"]=true,["#"]=true}
local binary={}
for op in ("or and + - * / % ^ .. == ~= < > <= >="):gmatch("%S+") do binary[op]=true end
local literal={number=true,string=true,["true"]=true,["false"]=true,["nil"]=true,["..."]=true}
local label={[tokens.IDENT]="identifier",[tokens.NUMBER]="number",[tokens.STRING]="string"}
local final="end of file"
local function diagnose(context,stream,repl)
    local index=1
    local token=stream[index]
    -- Keep the lexer token for highlighting. In a name position Lua also
    -- accepts goto as an identifier, including in incomplete assignments.
    local function at(word)
        return token.word==word or word=="identifier" and token.word=="goto"
    end
    local function shift()
        local old=token
        index=index+1
        token=stream[index] or token
        return old
    end
    local function accept(word) if at(word) then return shift() end end
    local function span(t,text) return mark(t.a,t.b,text) end
    local function fail(code,text,...)
        error(errors.diagnostic(code,text,...),0)
    end
    local function unexpected(code,detail)
        fail(code or "unexpected_token","Unexpected "..token.word.."."..(detail and " Expected "..detail.."." or ""),span(token))
    end
    local function need(word) return accept(word) or unexpected() end
    local function variable()
        return accept("identifier") or unexpected("expected_var","a variable name")
    end
    local function close(first,word)
        if accept(word) then return end
        fail("unclosed_brackets","Unexpected "..token.word..". Are you missing a closing bracket?",
            span(first,"Brackets were opened here."),span(token,"Unexpected "..token.word.." here."))
    end
    local function equals(key)
        local tip=key and "Wrap the preceding expression in [ and ] to use it as a table key."
            or "Replace this with == to check if two values are equal."
        fail(key and "table_key_equals" or "use_double_equals","Unexpected = in expression.",span(token),"Tip: "..tip)
    end
    local function canExpression()
        return literal[token.word] or unary[token.word] or at("identifier") or at("(") or at("{") or at("function")
    end
    local expression,body,statement
    local function values(call)
        expression()
        while at(",") do
            local comma=shift()
            if call and at(")") then
                fail("trailing_call_comma","Unexpected ) in function call.",span(token),
                    span(comma,"Tip: Try removing this ,."))
            end
            expression()
        end
    end
    local function constructor()
        local opening=shift()
        while at("[") or canExpression() do
            local keyed=false
            local bracket=accept("[")
            if bracket then
                expression()
                close(bracket,"]")
                need("=")
                keyed=true
            elseif at("identifier") and stream[index+1].word=="=" then
                shift()
                shift()
                keyed=true
            end
            expression()
            if at("=") then equals(not keyed) end
            if not (accept(",") or accept(";")) then
                if at("[") or canExpression() then
                    local gap=stream[index-1].b+1
                    fail("missing_table_comma","Unexpected "..token.word.." in table.",span(token),
                        mark(gap,gap,"Are you missing a comma here?"))
                end
                break
            end
        end
        close(opening,"}")
    end
    local function arguments()
        local first=accept("(")
        if first then
            if canExpression() then values(true) end
            close(first,")")
        elseif at("{") then constructor()
        elseif not accept("string") then unexpected() end
    end
    local function prefix()
        local first=accept("(")
        if first then expression() close(first,")") else variable() end
        local call,grouped=false,first~=nil
        while true do
            local bracket=accept("[")
            if bracket then
                expression()
                close(bracket,"]")
                call=false
            elseif accept(".") then need("identifier") call=false
            elseif accept(":") then need("identifier") arguments() call=true
            elseif at("(") or at("{") or at("string") then arguments() call=true
            else break end
            grouped=false
        end
        return call,grouped
    end
    local function parameters(first)
        local open=accept("(") or unexpected("expected_function_args","( to start function arguments")
        if at("identifier") then
            shift()
            while accept(",") do
                if accept("...") then break end
                variable()
            end
        else accept("...") end
        close(open,")")
        body(first)
        need("end")
    end
    expression=function()
        -- All binary operators require another operand. Precedence is handled
        -- by the compiler, so long arithmetic chains can be scanned iteratively.
        while true do
            while unary[token.word] do shift() end
            if literal[token.word] then shift()
            elseif at("identifier") or at("(") then prefix()
            elseif at("{") then constructor()
            elseif at("function") then parameters(shift())
            else unexpected("expected_expression","an expression") end
            if not binary[token.word] then break end
            shift()
        end
    end
    local function assign()
        local call,grouped=prefix()
        if call then return end
        local many=at(",")
        while accept(",") do
            if not at("identifier") and not at("(") then variable() end
            prefix()
        end
        if accept("=") then values() return end
        local pos=stream[index-1].b+1
        local lineBreak=at(final) or (context.get_pos and context.get_pos(pos-1)~=context.get_pos(token.a))
        local message="Unexpected "..token.word.." after name."
        if many then
            fail("standalone_names",message,mark(token.a,token.a),"Did you mean to assign this?")
        elseif lineBreak then
            fail("standalone_name_call",message,mark(pos,pos,"Expected something before the end of the line."),
                "Tip: Use () to call with no arguments.")
        elseif grouped then unexpected()
        else fail("standalone_name",message,mark(token.a,token.a),"Did you mean to assign this or call it as a function?") end
    end

    local function conditional(first)
        while true do
            expression()
            if at("=") then equals(false) end
            if not accept("then") then
                fail("expected_then","Expected then after if condition.",span(first,"If statement started here."),
                    mark(token.a,token.a,"Expected then before here."))
            end
            body(first,true)
            if not at("elseif") then break end
            first=shift()
        end
        if at("else") then body(shift()) end
        need("end")
    end
    local function extraEnd()
        fail("unexpected_end","Unexpected end.",span(token),
            "Your program contains more ends than needed. Check each block (if, for, function, ...) only has one end.")
    end
    statement=function()
        if at("goto") and stream[index+1].word=="identifier" then shift() shift() return end
        if at("identifier") or at("(") then assign() return end
        local first=token
        if accept(";") or accept("break") then return
        elseif accept("::") then
            need("identifier")
            if not accept("::") then
                fail("unclosed_label","Unexpected "..token.word..".",span(first,"Label was started here."),
                    span(token,"Tip: Try adding :: here."))
            end
        elseif accept("do") then body(first) need("end")
        elseif accept("repeat") then
            body(first)
            if at("end") then extraEnd() end
            if not accept("until") then unexpected("expected_var","a variable name") end
            expression()
        elseif accept("while") then
            expression()
            if at("=") then equals(false) end
            need("do")
            body(first)
            need("end")
        elseif accept("for") then
            variable()
            if accept("=") then
                expression()
                need(",")
                expression()
                if accept(",") then expression() end
            else
                while accept(",") do variable() end
                need("in")
                values()
            end
            need("do")
            body(first)
            need("end")
        elseif accept("if") then conditional(first)
        elseif accept("local") then
            local fn=accept("function")
            variable()
            if fn then
                if at(".") or at(":") then
                    fail("local_function_dot","Cannot use local function with a table key.",
                        span(token,token.word.." appears here."),span(first,"Tip: Try removing this local keyword."))
                end
                parameters({a=first.a,b=fn.b})
            else
                while accept(",") do variable() end
                if accept("=") then values() end
            end
        elseif accept("function") then
            variable()
            while accept(".") do need("identifier") end
            if accept(":") then need("identifier") end
            parameters(first)
        elseif at("end") then extraEnd()
        else unexpected("expected_statement","a statement") end
    end
    body=function(first,branch)
        local returned=false
        while true do
            if at(final) or at("end") or at("until") or at(")") or at("else") or at("elseif") then
                if first and first.word~="repeat" and not at("end") and not (branch and (at("else") or at("elseif"))) then
                    fail("expected_end","Unexpected "..token.word..". Expected end or another statement.",
                        span(first,"Block started here."),span(token,"Expected end of block here."))
                end
                return
            end
            if returned then unexpected("expected_statement","a statement") end
            if accept("return") then
                if canExpression() then values() end
                accept(";")
                returned=true
            else statement() end
        end
    end
    if repl then
        values()
        if not at(final) then unexpected() end
    else
        body()
        if at("end") then extraEnd() end
        if not at(final) then unexpected("expected_statement","a statement") end
    end
end
local function parse(context,get_next,start)
    local input,stream={},{}
    while true do
        local kind,a,b,name=get_next()
        kind=kind or tokens.EOF
        if kind==tokens.ERROR then return false end
        if kind~=tokens.COMMENT then
            local text=assert(spelling[kind],"Unknown token")
            a=a or (#stream==0 and 1 or stream[#stream].b+1)
            stream[#stream+1]={word=label[kind] or text,a=a,b=b or a}
            if kind==tokens.EOF then break end
            input[#input+1]=kind==tokens.IDENT and (name or "x") or text
        end
    end
    local valid,reason=compile(table.concat(input,"\n"),start)
    if valid then return true end
    local ok,problem=pcall(diagnose,context,stream,start==2)
    if ok or type(problem)~="table" then
        local row=tonumber(reason:match(":(%d+):"))
        local t=stream[row] or stream[#stream]
        problem=errors.diagnostic("unexpected_token",reason,mark(t.a,t.b))
    end
    context.report(problem)
    return false
end
return {tokens=tokens,symbols=symbols,parse=parse,compile=compile,program=1,repl_exprs=2}
