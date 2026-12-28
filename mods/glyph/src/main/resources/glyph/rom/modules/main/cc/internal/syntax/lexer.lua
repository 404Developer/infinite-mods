local parser=require("cc.internal.syntax.parser")
local E=require("cc.internal.syntax.errors")
local T=parser.tokens
local mark=E.mark
local suggestions={
    ["!="]={T.NE,"wrong_ne","~= to check if two values are not equal"},
    ["!"]={T.NOT,"wrong_not","not to negate a boolean"},
    ["&&"]={T.AND,"wrong_and","and to check if both values are true"},
    ["||"]={T.OR,"wrong_or","or to check if either value is true"},
}
-- Offsets include both end points. Skip trivia before locating the start
-- and preserve line boundaries inside escaped strings and long comments.
local function lex_one(context,str,pos)
    local from=pos or 1
    local at=str:match("^%s*()",from)
    local function lines(last)
        if not context.line or from>last then return end
        local text,offset=str:sub(from,last),from-1
        while from<=last do
            local at=text:find("[\r\n]",from-offset)
            if not at then break end
            local nl=at+offset
            local pair=str:sub(nl,nl+1)
            from=nl+((pair=="\r\n" or pair=="\n\r") and 2 or 1)
            context.line(from)
        end
    end
    lines(at-1)
    if at>#str then return nil end
    local function finish(kind,last,name)
        lines(last)
        return kind,at,last,name
    end
    local function warn(...) context.report(E.diagnostic(...)) end
    local ch,pair=str:sub(at,at),str:sub(at,at+1)
    local comment=pair=="--"
    local open=comment and at+2 or at
    local eq,body=str:match("^%[(=*)%[()",open)
    if eq then
        local closer="]"..eq.."]"
        local first,last=str:find(closer,body,true)
        local nested=eq=="" and str:find("[[",body,true)
        if nested and nested<(first or #str+1) then
            lines(nested-1)
            warn("nested_long_str","[[ cannot be nested inside another [[ ... ]]",mark(nested,nested+1))
        end
        if not last then
            local kind=comment and "comment" or "string"
            warn("unfinished_long_"..kind,"This "..kind.." was never finished.",
                mark(at,body-1,(comment and "Comment" or "String").." was started here."),
                "We expected a closing delimiter ("..closer..") somewhere after this "..kind.." was started.")
        end
        return finish(comment and T.COMMENT or T.STRING,last or #str)
    end
    if comment then return finish(T.COMMENT,(str:find("[\r\n]",open) or #str+1)-1) end
    if pair=="[=" then
        local stop=str:match("^%[=+()",at)
        warn("malformed_long_string","Incorrect start of a long string.",mark(at,stop),
            "Tip: If you wanted to start a long string here, add an extra [ here.")
        return finish(T.ERROR,stop)
    end
    if ch=="'" or ch=='"' then
        local i=at+1
        while i<=#str do
            local c=str:sub(i,i)
            if c==ch then return finish(T.STRING,i) end
            if c=="\n" or c=="\r" then break end
            if c=="\\" then
                if i==#str then
                    lines(i-1)
                    warn("unfinished_string_escape","This string is not finished.",mark(at,at,"String started here."),
                        mark(i,i,"An escape sequence was started here, but with nothing following it."))
                    return finish(T.STRING,i)
                end
                local next=str:sub(i+1,i+2)
                if next:sub(1,1)=="z" then i=str:match("^%s*()",i+2)
                elseif next=="\r\n" or next=="\n\r" then i=i+3
                else i=i+2 end
            else i=i+1 end
        end
        local stop=str:find("[\r\n]",at) or i
        warn("unfinished_string","This string is not finished. Are you missing a closing quote ("..ch..")?",
            mark(at,at,"String started here."),mark(stop,stop,"Expected a closing quote here."))
        return finish(T.STRING,i-1)
    end
    local word=str:match("^[%a_][%w_]*",at)
    if word then return finish(parser.symbols[word] or T.IDENT,at+#word-1,word) end
    if ch:match("%d") or pair:match("^%.%d") then
        local exponent=pair:lower()=="0x" and "[pP]" or "[eE]"
        local i=at+1
        while i<=#str do
            local c=str:sub(i,i)
            if c:match(exponent) and str:sub(i+1,i+1):match("[+%-]") then i=i+2
            elseif c:match("[%w%.]") then i=i+1
            else break end
        end
        if not tonumber(str:sub(at,i-1)) then
            warn("malformed_number","This isn't a valid number.",mark(at,i-1),
                "Numbers must be in one of the following formats: 123, 3.14, 23e35, 0x01AF.")
        end
        return finish(T.NUMBER,i-1)
    end
    local correction=suggestions[pair] or suggestions[ch]
    if correction then
        local stop=at+(suggestions[pair] and #pair-1 or 0)
        warn(correction[2],"Unexpected character.",mark(at,stop),"Tip: Replace this with "..correction[3]..".")
        return finish(correction[1],stop)
    end
    for n=math.min(3,#str-at+1),1,-1 do
        local token=parser.symbols[str:sub(at,at+n-1)]
        if token then return finish(token,at+n-1) end
    end
    warn("unexpected_character","Unexpected character.",mark(at,at,"This character isn't usable in Lua code."))
    return finish(T.ERROR,at+2)
end
return {lex_one=lex_one}
