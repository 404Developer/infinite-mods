-- Glyph's resident Lua environment. Game requests are resumed only by the world thread.
local id, kind, label, nativePalette, openFileLimit, libraries, serverOptions, nativeWidth, nativeHeight = ...
_CC_DEFAULT_SETTINGS=serverOptions or ""
local rawYield, unpack = coroutine.yield, table.unpack
-- Only native service calls cross the interpreter pipe. Ordinary coroutine yields
-- stay in Lua, including the event filters used by parallel tasks and user code.
local driver,service=coroutine.running(),{}
local rawResume=coroutine.resume
local gameSample
local flushPanel,serviceCount=nil,0
local function host(...)
    gameSample=nil
    serviceCount=serviceCount+1
    if coroutine.running()==driver then return rawYield(...) end
    return rawYield(service,...)
end
local function resumeLua(thread,...)
    local result=table.pack(rawResume(thread,...))
    while result[1] and result[2]==service do
        result=table.pack(rawResume(thread,host(unpack(result,3,result.n))))
    end
    return unpack(result,1,result.n)
end
coroutine.resume=resumeLua
function coroutine.wrap(fn)
    local thread=coroutine.create(fn)
    return function(...)
        local result=table.pack(resumeLua(thread,...))
        if not result[1] then error(result[2],2) end
        return unpack(result,2,result.n)
    end
end
local function serviceRequest(binding,op, ...)
    if flushPanel then flushPanel() end
    local args = table.pack(...)
    for i=1,args.n do args[i] = args[i]==nil and "" or tostring(args[i]) end
    local results = table.pack(host(op,unpack(args,1,args.n)))
    if results[1] == "ERR" then error(results[2],(op=="file" or op=="rednet" or op=="web") and 0 or 3) end
    -- Record the successful access here so the method's tail call keeps
    -- Lua errors at the line in the caller's program.
    if binding then binding.checked=serviceCount end
    return unpack(results,2,results.n)
end
local function rpc(...) return serviceRequest(nil,...) end
local function names(s)
    local result = {}
    for name in s:gmatch("%S+") do result[#result+1]=name end
    return result
end
local function bool(x) return x=="true" end
local function finite(i,n)
    if type(n)=="number" and n==n and math.abs(n)<math.huge then return n end
    local desc=type(n)=="number" and (n~=n and "nan" or n<0 and "-inf" or "inf") or type(n)
    error("bad argument #"..i.." (number expected, got "..desc..")",3)
end
-- Integer arguments first truncate to a signed long, then keep the low 32 bits.
local function int32(i,value)
    local n=math.modf(finite(i,value))
    if n>=2^63 then return -1 end
    if n< -2^63 then return 0 end
    n=n%2^32
    return n>=2^31 and n-2^32 or n
end
local function numeric(...) local a={...} for i,v in ipairs(a) do a[i]=tonumber(v) end return unpack(a) end
local function outcome(ok,reason)
    if reason==nil then return bool(ok) end
    return bool(ok),reason
end
local function checkArg(index,value,wanted,alternate)
    if type(value)~=wanted and type(value)~=alternate then
        local kind=wanted..(alternate and " or "..alternate or "")
        error("bad argument #"..index.." ("..kind.." expected, got "..type(value)..")",3)
    end
    return value
end
bit={band=bit32.band,bor=bit32.bor,bxor=bit32.bxor,bnot=bit32.bnot,
    blshift=bit32.lshift,brshift=bit32.arshift,blogic_rshift=bit32.rshift}
local alphabet = "0123456789abcdef"
colors = {}
for i,k in ipairs(names("white orange magenta lightBlue yellow lime pink gray lightGray cyan purple blue brown green red black")) do
    colors[k]=2^(i-1)
end
colours = colors
colors.grey,colors.lightGrey = colors.gray,colors.lightGray
function colors.combine(...)
    for i=1,select("#",...) do checkArg(i,select(i,...),"number") end
    return bit32.bor(...)
end
function colors.subtract(c,...)
    checkArg(1,c,"number")
    for i=1,select("#",...) do checkArg(i+1,select(i,...),"number") end
    return bit32.band(c,bit32.bnot(bit32.bor(...)))
end
function colors.test(a,b)
    checkArg(1,a,"number") checkArg(2,b,"number")
    return bit32.band(a,b)==b
end
function colors.toBlit(c)
    checkArg(1,c,"number")
    if c<1 or c>65535 or c~=c then error("Colour out of range",2) end
    local n=1
    while c>=2 do c=math.floor(c/2) n=n+1 end
    return alphabet:sub(n,n)
end
function colors.fromBlit(c)
    checkArg(1,c,"string")
    local n=#c==1 and alphabet:find(c,1,true)
    if n then return 2^(n-1) end
end
function colors.packRGB(r,g,b)
    checkArg(1,r,"number") checkArg(2,g,"number") checkArg(3,b,"number")
    return math.floor(r*255)*65536+math.floor(g*255)*256+math.floor(b*255)
end
function colors.unpackRGB(c)
    checkArg(1,c,"number")
    return math.floor(c/65536)%256/255, math.floor(c/256)%256/255,c%256/255
end
function colors.rgb8(a,b,c) if b then return colors.packRGB(a,b,c) else return colors.unpackRGB(a) end end

local screens,refresh = {},{}
local invalidate
local function paletteIndex(c) return tonumber(colors.toBlit(int32(1,c)),16) end
local function colourAt(palette,c)
    local i=paletteIndex(c)*6
    return colors.unpackRGB(tonumber(palette:sub(i+1,i+6),16))
end
local function paletteHex(r,g,b)
    local rgb
    if g==nil and b==nil then rgb=int32(2,r)%16777216
    else
        local function bound(n) return math.min(1,math.max(0,n)) end
        rgb=colors.packRGB(bound(finite(2,r)),bound(finite(3,g)),bound(finite(4,b)))
    end
    return string.format("%06x",rgb)
end
local function makeScreen(W,H,colour)
    local t = {}
    local x,y,fg,bg,blink = 1,1,1,32768,false
    local palette,swatches=nativePalette,{}
    local rows,ink,paper,dirty = {},{},{},false
    local function reset(i)
        rows[i],ink[i],paper[i]=(" "):rep(W),colors.toBlit(fg):rep(W),colors.toBlit(bg):rep(W)
        dirty=true
    end
    function t.clear() for i=1,H do reset(i) end end
    function t.clearLine() if y>=1 and y<=H then reset(y) end end
    function t.getSize() return W,H end
    function t.isColor() return colour end
    t.isColour=t.isColor
    local function onScreen(a,b)
        return a>=1 and a<=W and b>=1 and b<=H
    end
    local function moveCursor(a,b)
        if blink and (a~=x or b~=y) and (onScreen(x,y) or onScreen(a,b)) then dirty=true end
        x,y=a,b
    end
    function t.setCursorPos(a,b) moveCursor(int32(1,a),int32(2,b)) end
    function t.getCursorPos() return x,y end
    function t.setCursorBlink(on)
        checkArg(1,on,"boolean")
        if blink~=on and onScreen(x,y) then dirty=true end
        blink=on
    end
    function t.getCursorBlink() return blink end
    function t.setTextColor(c)
        local nextColour=2^paletteIndex(c)
        if blink and fg~=nextColour and onScreen(x,y) then dirty=true end
        fg=nextColour
    end
    function t.setBackgroundColor(c) bg=2^paletteIndex(c) end
    function t.getTextColor() return fg end
    function t.getBackgroundColor() return bg end
    t.setTextColour,t.getTextColour=t.setTextColor,t.getTextColor
    t.setBackgroundColour,t.getBackgroundColour=t.setBackgroundColor,t.getBackgroundColor
    function t.getPaletteColor(c)
        local rgb=swatches[paletteIndex(c)]
        if rgb then return unpack(rgb) end
        return colourAt(palette,c)
    end
    function t.setPaletteColor(c,r,g,b)
        local slot=paletteIndex(c)
        local i=slot*6
        local hex=paletteHex(r,g,b)
        swatches[slot]=g~=nil and {r,g,b} or nil
        if palette:sub(i+1,i+6)~=hex then
            palette=palette:sub(1,i)..hex..palette:sub(i+7)
            dirty=true
        end
    end
    t.getPaletteColour,t.setPaletteColour=t.getPaletteColor,t.setPaletteColor
    function t.scroll(n)
        n=int32(1,n)
        if n==0 then return end
        local start,finish,step=1,H,1
        if n<0 then start,finish,step=H,1,-1 end
        for i=start,finish,step do
            if i+n<1 or i+n>H then reset(i)
            else rows[i],ink[i],paper[i]=rows[i+n],ink[i+n],paper[i+n] end
        end
        dirty=true
    end
    function t.blit(s,f,b)
        checkArg(1,s,"string") checkArg(2,f,"string") checkArg(3,b,"string")
        if #s~=#f or #s~=#b then error("Arguments must be the same length",2) end
        local left,right=math.max(x,1),math.min(W,x+#s-1)
        if left<=right and y>=1 and y<=H then
            local function update(lines,text)
                lines[y]=lines[y]:sub(1,left-1)..text:sub(left-x+1,right-x+1)..lines[y]:sub(right+1)
            end
            update(rows,s) update(ink,f:lower()) update(paper,b:lower())
            dirty=true
        end
        -- A fully clipped write can still bring the cursor back into the first column.
        moveCursor(int32(1,x+#s),y)
    end
    function t.write(s)
        s=tostring(s)
        t.blit(s,colors.toBlit(fg):rep(#s),colors.toBlit(bg):rep(#s))
    end
    t.clear()
    screens[""]=function()
        if dirty then
            dirty=false
            local visible=blink and onScreen(x,y)
            rpc("paint","",table.concat(rows),table.concat(ink),table.concat(paper),W,H,2,palette,
                visible and x or 0,visible and y or 0,paletteIndex(fg))
        end
    end
    return t
end

-- Only one batch is pending at a time. Switching ports, asking for a result or
-- yielding to the host orders the writes before the next observable operation.
local function makePanel(side,call)
    local t,ops,bytes={}, {},0
    local w,h,scale,fine,palette,x,y,fg,bg,blink,seen
    local tones,swatches="",{}
    local function sync()
        if flushPanel==sync then flushPanel=nil end
        local batch=ops
        ops,bytes={},0
        local a,b,halves,dense,pal,cx,cy,ink,paper,on,exact=call("panel",unpack(batch))
        exact=exact or ""
        if exact~=tones then
            tones,swatches=exact,{}
            local slot=0
            for triple in (exact..";"):gmatch("([^;]*);") do
                if triple~="" then
                    local r,g,b=triple:match("^([^,]+),([^,]+),([^,]+)$")
                    swatches[slot]={tonumber(r),tonumber(g),tonumber(b)}
                end
                slot=slot+1
            end
        end
        w,h,scale,fine,palette=tonumber(a),tonumber(b),tonumber(halves)/2,bool(dense),pal
        x,y,fg,bg,blink=tonumber(cx),tonumber(cy),2^tonumber(ink),2^tonumber(paper),bool(on)
        seen=serviceCount
    end
    local function update()
        if seen~=serviceCount or flushPanel then sync() end
    end
    local function queue(...)
        if flushPanel and flushPanel~=sync then flushPanel() end
        for i=1,select("#",...) do
            local v=select(i,...)
            ops[#ops+1]=v
            if type(v)=="string" then bytes=bytes+#v end
        end
        flushPanel=sync
        -- A host call may have detached or locked the wall. Resolve the
        -- first write in this turn inside the caller's own pcall. Later
        -- strokes in the same turn can still share a batch.
        if seen~=serviceCount or #ops>=252 or bytes>=65536 then sync() end
    end
    local function emit(text,f,b)
        if #text==0 then update() return end
        -- Clip very long writes into bounded requests, preserving the ending cursor.
        for start=1,#text,16384 do
            local finish=start+16383
            if f then queue("blit",text:sub(start,finish),f:sub(start,finish),b:sub(start,finish))
            else queue("write",text:sub(start,finish)) end
        end
    end
    function t.isColor() return bool(call("isColor")) end
    function t.getSize() update() return w,h end
    function t.clear() queue("clear") end
    function t.clearLine() queue("line") end
    function t.setCursorPos(a,b) queue("at",int32(1,a),int32(2,b)) end
    function t.getCursorPos() update() return x,y end
    function t.setCursorBlink(on) queue("blink",checkArg(1,on,"boolean")) end
    function t.getCursorBlink() update() return blink end
    function t.setTextColor(c) queue("fg",paletteIndex(c)) end
    function t.getTextColor() update() return fg end
    function t.setBackgroundColor(c) queue("bg",paletteIndex(c)) end
    function t.getBackgroundColor() update() return bg end
    function t.setPaletteColor(c,r,g,b)
        local key,hex=paletteIndex(c),paletteHex(r,g,b)
        local exact=""
        if g~=nil then
            local rr,gg,bb=colors.unpackRGB(tonumber(hex,16))
            if r~=rr or g~=gg or b~=bb then exact=string.format("%.17g,%.17g,%.17g",r,g,b) end
        end
        queue("palette",key,hex,exact)
    end
    function t.getPaletteColor(c)
        update()
        local rgb=swatches[paletteIndex(c)]
        if rgb then return unpack(rgb) end
        return colourAt(palette,c)
    end
    t.isColour=t.isColor
    t.setTextColour,t.getTextColour=t.setTextColor,t.getTextColor
    t.setBackgroundColour,t.getBackgroundColour=t.setBackgroundColor,t.getBackgroundColor
    t.getPaletteColour,t.setPaletteColour=t.getPaletteColor,t.setPaletteColor
    function t.scroll(n) queue("scroll",int32(1,n)) end
    function t.write(text) emit(tostring(text)) end
    function t.blit(text,f,b)
        checkArg(1,text,"string") checkArg(2,f,"string") checkArg(3,b,"string")
        if #text~=#f or #text~=#b then error("Arguments must be the same length",2) end
        emit(text,f,b)
    end
    function t.setTextScale(n)
        local halves=math.floor(finite(1,n)*2)
        if halves<1 or halves>10 then error("Expected number in range 0.5-5",2) end
        queue("scale",halves)
    end
    function t.getTextScale() update() return scale end
    function t.setFineGrid(enabled) queue("fine",checkArg(1,enabled,"boolean")) end
    function t.getFineGrid() update() return fine end
    refresh[side]=sync
    sync()
    return t
end
local pocketSize=kind:find("Pocket")
local native=makeScreen(tonumber(nativeWidth) or (pocketSize and 26 or 51),
    tonumber(nativeHeight) or (pocketSize and 20 or 19),kind:find("Gilded")~=nil or kind=="Runic_Terminal")
local current=native
local function flush() for _,send in pairs(screens) do send() end end
term={native=function() return native end,current=function() return current end}
function term.nativePaletteColor(c) return colourAt(nativePalette,c) end
term.nativePaletteColour=term.nativePaletteColor
function term.redirect(t)
    checkArg(1,t,"table")
    if t==term then error("term is not a recommended redirect target, try term.current() instead",2) end
    for name in pairs(native) do
        if type(t[name])~="function" then
            t[name]=function() error("Redirect object is missing method "..name..".",2) end
        end
    end
    local old=current current=t return old
end
for k in pairs(native) do term[k]=function(...) return current[k](...) end end
local function newline()
    local _,h=term.getSize()
    local _,y=term.getCursorPos()
    term.setCursorPos(1,math.min(y+1,h))
    if y>=h then term.scroll(1) end
end
function write(v)
    checkArg(1,v,"string","number")
    local s,x=tostring(v),term.getCursorPos()
    local width=math.max(1,(term.getSize()))
    -- Keep normal words intact. Send a whole run per line so a paragraph on
    -- a shared Display does not need a round trip for every space.
    local first,i,lines=1,1,0
    local function wrap(skip)
        if i>first then term.write(s:sub(first,i-1)) end
        newline()
        i=i+skip
        first,x,lines=i,1,lines+1
    end
    while i<=#s do
        local c=s:byte(i)
        if c==10 then
            wrap(1)
        elseif c==32 or c==9 then
            x=x+1 i=i+1
        else
            local stop=s:find("[ \t\n]",i) or #s+1
            if stop-i<=width and x+stop-i-1>width then wrap(0) end
            while i<stop do
                if x>width then wrap(0) end
                local take=math.min(stop-i,width-x+1)
                i=i+take x=x+take
            end
        end
    end
    if first<=#s then term.write(s:sub(first)) end
    return lines
end
function print(...)
    local count,lines=select("#",...),0
    for i=1,count do
        local text=tostring(select(i,...))
        lines=lines+write(i==count and text or text.."\t")
    end
    return lines+write("\n")
end
function printError(...)
    if not term.isColour() then print(...) return end
    local c=term.getTextColor() term.setTextColor(colors.red) print(...) term.setTextColor(c)
end

-- Data messages are parsed as literals. A remote sender cannot supply executable source.
textutils={}
do
    local keyword={}
    for _,word in ipairs(names("and break do else elseif end false for function goto if in local nil not or repeat return then true until while")) do
        keyword[word]=true
    end
    local function identifier(s)
        return type(s)=="string" and s:match("^[%a_][%w_]*$") and not keyword[s]
    end
    function textutils.serialize(v,options)
        options=options or {}
        local compact=options.compact
        local seen={}
        local function encode(value,depth)
            local kind=type(value)
            if kind=="nil" or kind=="boolean" then return tostring(value) end
            if kind=="string" then return string.format("%q",value) end
            if kind=="number" then
                if value~=value then return "0/0" end
                if math.abs(value)==math.huge then return value<0 and "-1/0" or "1/0" end
                return tostring(value)
            end
            if kind~="table" then error("Cannot serialize type "..kind,0) end
            if seen[value] then error("Cannot serialize table with recursive entries",0) end
            if seen[value]==false and not options.allow_repetitions then error("Cannot serialize table with repeated entries",0) end
            seen[value]=true
            local entries={}
            while rawget(value,#entries+1)~=nil do entries[#entries+1]=encode(rawget(value,#entries+1),depth+1) end
            local count=#entries
            for key,item in next,value do
                if type(key)~="number" or key<1 or key>count or key%1~=0 then
                    local label=identifier(key) and key or "["..encode(key,depth+1).."]"
                    entries[#entries+1]=label..(compact and "=" or " = ")..encode(item,depth+1)
                end
            end
            seen[value]=false
            if #entries==0 then return "{}" end
            if compact then return "{"..table.concat(entries,",")..",}" end
            local indent="\n"..("  "):rep(depth)
            return "{"..indent.."  "..table.concat(entries,","..indent.."  ")..","..indent.."}"
        end
        return encode(v,0)
    end
    textutils.serialise=textutils.serialize

    local function parse(s)
        local p=1
        local function skip()
            while true do
                p=s:match("^%s*()",p)
                if s:sub(p,p+1)~="--" then return end
                local eq,start=s:match("^%-%-%[(=*)%[()",p)
                if start then
                    local _,last=s:find("]"..eq.."]",start,true)
                    p=assert(last)+1
                else p=s:find("[\r\n]",p+2) or #s+1 end
            end
        end
        local function token(c)
            skip()
            if s:sub(p,p)==c then p=p+1 return true end
        end
        local special={n="\n",r="\r",t="\t",b="\b",v="\v",f="\f",a="\a"}
        local function quoted(quote)
            local parts={}
            while p<=#s do
                local c=s:sub(p,p)
                p=p+1
                if c==quote then return table.concat(parts) end
                if c=="\\" then
                    local d=s:match("^%d%d?%d?",p)
                    if d then c=string.char(tonumber(d)) p=p+#d
                    else
                        c=s:sub(p,p) p=p+1
                        if c=="x" then c=string.char(tonumber(assert(s:match("^%x%x",p)),16)) p=p+2
                        elseif c=="z" then skip() c=""
                        else c=special[c] or c end
                    end
                end
                parts[#parts+1]=c
            end
            error("Unterminated string")
        end
        -- Evaluate numeric expressions only. Never execute code from a file,
        -- modem packet or settings entry.
        local precedence={["+"]=1,["-"]=1,["*"]=2,["/"]=2,["%"]=2,["^"]=4}
        local function number(level)
            local n
            if token("-") then n=-number(3)
            elseif token("(") then n=number(1) assert(token(")"))
            else
                local word=s:match("^0[xX]%x+%.?%x*[pP][+-]?%d+",p)
                    or s:match("^0[xX]%x+%.?%x*",p)
                    or s:match("^%d*%.?%d+[eE][+-]?%d+",p)
                    or s:match("^%d+%.?%d*",p) or s:match("^%.%d+",p)
                n=assert(tonumber(word))
                p=p+#word
            end
            while true do
                skip()
                local op=s:sub(p,p)
                local rank=precedence[op]
                if not rank or rank<level then return n end
                p=p+1
                local rhs=number(op=="^" and rank or rank+1)
                if op=="+" then n=n+rhs elseif op=="-" then n=n-rhs
                elseif op=="*" then n=n*rhs elseif op=="/" then n=n/rhs
                elseif op=="%" then n=n%rhs else n=n^rhs end
            end
        end
        local function value(depth)
            if token("{") then
                local t,index={},1
                while not token("}") do
                    local k
                    if token("[") then
                        k=value(depth+1)
                        assert(token("]") and token("="))
                    else
                        local key,nextPos=s:match("^([%a_][%w_]*)%s*=()",p)
                        if identifier(key) then k,p=key,nextPos
                        else k,index=index,index+1 end
                    end
                    t[k]=value(depth+1)
                    if not token(",") and not token(";") then assert(token("}")) break end
                end
                return t
            end
            if token('"') then return quoted('"') end
            if token("'") then return quoted("'") end
            local word=s:match("^[%a_][%w_]*",p)
            if not word then return number(1) end
            p=p+#word
            if word=="true" then return true elseif word=="false" then return false end
            assert(word=="nil")
        end
        local v=value(0)
        skip() assert(p>#s)
        return v
    end
    function textutils.unserialize(s)
        checkArg(1,s,"string")
        local ok,v=pcall(parse,s)
        if ok then return v end
    end
    textutils.unserialise=textutils.unserialize
    function textutils.complete(input,scope)
        checkArg(1,input,"string")
        if scope~=nil then checkArg(2,scope,"table") end
        local out,seen={},{}
        scope=scope or _G
        local colon=false
        while true do
            local k,separator,last=input:match("^([%a_][%w_]*)([%.:])()")
            if not k then break end
            if colon or not identifier(k) or type(scope)~="table" then return out end
            scope,input,colon=scope[k],input:sub(last),separator==":"
        end
        while type(scope)=="table" and not seen[scope] do
            seen[scope]=true
            for key,val in pairs(scope) do
                if identifier(key) and key:sub(1,#input)==input and not seen[key] then
                    seen[key]=true
                    local suffix=key:sub(#input+1)
                    if type(val)=="function" then suffix=suffix.."("
                    elseif colon then suffix=""
                    elseif type(val)=="table" and next(val) then suffix=suffix.."." end
                    if suffix~="" then out[#out+1]=suffix end
                end
            end
            local mt=getmetatable(scope)
            scope=type(mt)=="table" and mt.__index or nil
        end
        table.sort(out)
        return out
    end
end
function textutils.slowWrite(s,rate)
    if rate~=nil then checkArg(2,rate,"number") end
    local width=term.getSize()
    for blank,word in tostring(s):gmatch("(%s*)(%S*)") do
        for c in blank:gmatch(".") do write(c) sleep(1/(rate or 20)) end
        if #word<=width and #word>0 and term.getCursorPos()+#word>width+1 then newline() sleep(1/(rate or 20)) end
        for c in word:gmatch(".") do write(c) sleep(1/(rate or 20)) end
    end
end
function textutils.slowPrint(...) textutils.slowWrite(...) print() end
function textutils.formatTime(t,clock)
    checkArg(1,t,"number")
    if clock~=nil then checkArg(2,clock,"boolean") end
    local h=math.floor(t)%24
    return string.format("%d:%02d%s",clock and h or (h+11)%12+1,math.floor(t*60)%60,clock and "" or (h<12 and " AM" or " PM"))
end

os={}
-- The script compatibility level and the installed pack release are independent.
function os.version() return "CraftOS 1.9" end
do
    local release=_GLYPH_VERSION
    _GLYPH_VERSION=nil
    function os.glyphVersion() return release end
end
function os.getComputerID() return tonumber(id) end
os.computerID=os.getComputerID
if label=="" and select(11,...)~="true" then label=nil end
function os.getComputerLabel() if label~=nil then return label end end
os.computerLabel=os.getComputerLabel
function os.setComputerLabel(s)
    if s==nil then label=rpc("label")
    else label=rpc("label",checkArg(1,s,"string")) end
end
function os.clock() return tonumber(rpc("clock")) end
do
    local elapsed,expires=_GLYPH_MILLIS,0
    _GLYPH_MILLIS=nil
    local function clock(which,wall)
        if which==nil then which="ingame"
        elseif type(which)=="string" then which=which:lower()
        else error("Unsupported operation",0) end
        if which=="local" or which=="utc" then
            local stamp=rpc("epoch",wall and which=="local" and "wall" or which)
            return tonumber(stamp)
        end
        if which~="ingame" then error("Unsupported operation",0) end
        -- A tick can pass while the world answers a request. Reuse that
        -- answer for consecutive time, day and epoch reads in this slice.
        if not gameSample or elapsed()>=expires then
            local epoch,step=rpc("epoch","ingame")
            gameSample,expires=tonumber(epoch),elapsed()+(tonumber(step) or 33)
        end
        return gameSample
    end
    function os.epoch(which) return clock(which,false) end
    function os.time(which) return clock(which,true)%86400000/3600000 end
    function os.day(which)
        local day=math.floor(clock(which,true)/86400000)
        if not which or which:lower()=="ingame" then return day end
        return day+1
    end
end
function os.startTimer(n) return tonumber(rpc("timer",finite(1,n))) end
function os.cancelTimer(n) rpc("cancel",finite(1,n)) end
function os.setAlarm(t)
    t=finite(1,t)
    if t<0 or t>=24 then error("Number out of range",2) end
    return tonumber(rpc("alarm",t))
end
function os.cancelAlarm(n) rpc("cancelAlarm",finite(1,n)) end
function os.shutdown() if flushPanel then flushPanel() end host("halt") end
function os.reboot() if flushPanel then flushPanel() end host("reboot") end
local events={}
local roverEvent
local localTurns=0
local encodePacket,decodePacket=_GLYPH_ENCODE,_GLYPH_DECODE
_GLYPH_ENCODE,_GLYPH_DECODE=nil,nil
local rednetEvent
local transferEvent
local webEvent
-- Each event argument is a separate value. Preserve cycles and shared
-- subtables within an argument without following metatables or recursing.
do
    local function snapshot(root)
        if type(root)~="table" then return root end
        local pending,seen={root},{[root]={}}
        local function copy(t)
            if type(t)~="table" then return t end
            if not seen[t] then seen[t]={} pending[#pending+1]=t end
            return seen[t]
        end
        for _,source in ipairs(pending) do
            local dest=seen[source]
            for k,v in next,source do dest[copy(k)]=copy(v) end
        end
        return seen[root]
    end
    function os.queueEvent(name,...)
        checkArg(1,name,"string")
        if #events>=256 then return end
        local args=table.pack(name,...)
        for i=2,args.n do args[i]=snapshot(args[i]) end
        events[#events+1]=args
    end
end
-- Normalize hardware events exactly once. All listeners see the same typed values.
local function nextEvent(filter)
    if flushPanel then pcall(flushPanel) end
    flush()
    -- Local events remain FIFO. Periodically ask the host for input even
    -- when a program keeps appending its own yield events indefinitely.
    local a
    if #events>0 then
        localTurns=localTurns+1
        if localTurns>=32 then
            localTurns=0
            a=table.pack(rpc("poll",filter or ""))
        end
        if not a or a.n==0 then
            local pending=table.remove(events,1)
            if rednetEvent then rednetEvent(unpack(pending,1,pending.n)) end
            return pending
        end
    else
        localTurns=0
        a=table.pack(rpc("wait",filter or ""))
    end
    local name=a[1]
    if name=="turtle_response" and roverEvent then return roverEvent(a) end
    if name=="timer" or name=="alarm" or name=="key_up" then a[2]=tonumber(a[2])
    elseif name=="key" then a[2],a[3],a.n=tonumber(a[2]),bool(a[3]),3
    elseif name:sub(1,6)=="mouse_" then a[2],a[3],a[4]=tonumber(a[2]),tonumber(a[3]),tonumber(a[4])
    elseif name=="file_transfer" then a=table.pack(name,transferEvent(a))
    elseif name=="task_complete" then
        local lines,success={},bool(a[3])
        for i=4,a.n do lines[#lines+1]=a[i] end
        a=table.pack(name,tonumber(a[2]),true,success,lines,success and 1 or nil)
    elseif name=="http_check" then a[3]=bool(a[3])
    elseif webEvent and (name=="web_response" or name:sub(1,10)=="websocket_") then a=webEvent(a)
    elseif name=="monitor_resize" and refresh[a[2]] then
        if not pcall(refresh[a[2]]) then invalidate(a[2]) end
    elseif name=="peripheral_detach" then invalidate(a[2])
    elseif name=="modem_message" then
        a[3],a[4],a[5],a[6]=tonumber(a[3]),tonumber(a[4]),decodePacket(a[5]),tonumber(a[6])
    elseif name=="monitor_touch" then a[3],a[4]=tonumber(a[3]),tonumber(a[4]) end
    if rednetEvent then rednetEvent(unpack(a,1,a.n)) end
    return a
end
local function accepts(filter,name) return not filter or filter==name or name=="terminate" end
function os.pullEventRaw(filter)
    if filter~=nil and type(filter)~="string" then error("Expected an event name",2) end
    return rawYield(filter)
end
function os.pullEvent(filter)
    local a=table.pack(os.pullEventRaw(filter))
    if a[1]=="terminate" then error("Terminated",0) end
    return unpack(a,1,a.n)
end
function sleep(n)
    if n~=nil then checkArg(1,n,"number") end
    local timer=os.startTimer(n or 0)
    repeat local _,which=os.pullEvent("timer") until timer==which
end
os.sleep=sleep
local function inputLine(mask,history,complete,default,prompt,task)
    local start,row=term.getCursorPos()
    local text=default or ""
    local cursor,seen,prior=#text,history and #history+1 or 1,term.getCursorBlink()
    local matches,index={},1
    local left,painted=0,0
    if mask then mask=mask:sub(1,1) end
    local function suggest()
        matches=complete and cursor==#text and complete(text) or {}
        index=1
    end
    local function draw()
        local room=math.max(1,term.getSize()-start+1)
        if cursor<left then left=cursor
        elseif cursor-left>=room then left=cursor-room+1 end
        local shown=text:sub(left+1,left+room)
        local suffix=matches[index] and matches[index]:sub(1,room-#shown) or ""
        if mask then shown,suffix=mask:rep(#shown),mask:rep(#suffix) end
        term.setCursorPos(start,row)
        term.write(shown)
        if #suffix>0 then
            local fg,bg=term.getTextColor(),term.getBackgroundColor()
            term.setTextColor(colors.white) term.setBackgroundColor(colors.gray)
            term.write(suffix)
            term.setTextColor(fg) term.setBackgroundColor(bg)
        end
        -- Erase the end of our previous text, leaving adjacent labels alone.
        local used=#shown+#suffix
        if painted>used then term.write((" "):rep(math.min(painted,room)-used)) end
        painted=used
        term.setCursorPos(start+cursor-left,row)
    end
    local function insert(s)
        text=text:sub(1,cursor)..s..text:sub(cursor+1)
        cursor=cursor+#s
    end
    local function edit()
        term.setCursorBlink(true)
        suggest()
        draw()
        while true do
            local name,key,x,y=os.pullEventRaw()
            if name=="terminate" then error("Terminated",0) end
            if prompt and name=="run" then
                matches={} text=x or "program.lua" cursor=#text draw() newline()
                return key,text
            end
            if prompt and name=="file_transfer" then
                term.setCursorBlink(false)
                newline()
                prompt(key)
                start,row=term.getCursorPos()
                painted=0
                term.setCursorBlink(true)
                draw()
            end
            local before,old,recalled,completed=text,cursor,false,false
            if name=="line" then text=key cursor=#text break
            elseif name=="glyph_splice" and prompt and not mask and type(y)=="string" then
                local pos,count=tonumber(key),tonumber(x)
                -- The UI may still show the previous history item when the
                -- shell has already returned to the empty line.
                if pos and count and pos>=0 and pos<=#text and count>=0 and pos%1==0 and count%1==0 then
                    count=math.min(count,#text-pos)
                    cursor=pos
                    text=text:sub(1,pos)..text:sub(pos+count+1)
                    insert(y:match("^[^\r\n]*"))
                end
            elseif name=="char" or name=="paste" then insert(key:match("^[^\r\n]*"))
            elseif (name=="mouse_click" or name=="mouse_drag" and key==1) and y==row
                and x>=start and x<=term.getSize() then
                if prompt and name=="mouse_click" and key==1 and matches[index]
                    and left+x-start>=#text and left+x-start<#text+#matches[index] then
                    insert(matches[index])
                    completed=true
                else cursor=math.min(#text,left+x-start) end
            elseif name=="term_resize" then
                row=select(2,term.getCursorPos())
                draw()
            elseif name=="key" then
                if key==257 or key==335 then break
                elseif key==259 and cursor>0 then
                    text=text:sub(1,cursor-1)..text:sub(cursor+1) cursor=cursor-1
                    left=math.max(0,left-1)
                elseif key==261 then text=text:sub(1,cursor)..text:sub(cursor+2)
                elseif key==263 then cursor=math.max(0,cursor-1)
                elseif (key==258 or key==262) and matches[index] then insert(matches[index]) completed=true
                elseif key==262 then cursor=math.min(#text,cursor+1)
                elseif key==268 then cursor=0
                elseif key==269 then cursor=#text
                elseif key==265 or key==264 then
                    local step=key==265 and -1 or 1
                    if #matches>0 then index=(index-1+step)%#matches+1 draw()
                    elseif history then
                        seen=math.min(#history+1,math.max(seen+step,1))
                        text=history[seen] or "" cursor=#text
                        left,matches,recalled=0,{},true
                    end
                end
            end
            -- Only the shell supplies a task. Never mirror read() or a
            -- masked value, even when the terminal is opened mid-program.
            if task and prompt and not mask then
                task.promptText=text
                if completed or recalled then task.promptEdit=true end
            end
            if before~=text or old~=cursor or recalled then
                if not recalled then suggest() end
                draw()
            end
        end
        matches={} draw()
        term.setCursorBlink(false)
        newline()
        return text
    end
    if not prompt then rpc("reading",true) end
    local ok,line,file=pcall(edit)
    term.setCursorBlink(not ok and prior or false)
    if not prompt then rpc("reading",false) end
    if not ok then error(line,0) end
    return line,file
end
function read(mask,history,complete,default)
    checkArg(1,mask,"string","nil")
    checkArg(2,history,"table","nil")
    checkArg(3,complete,"function","nil")
    checkArg(4,default,"string","nil")
    local line=inputLine(mask,history,complete,default)
    return line
end
parallel={}
local fault=setmetatable({},{__mode="k"})
local guardDepth=_GLYPH_GUARDS
_GLYPH_GUARDS=nil
function parallel.getErrorThread(reason)
    local last=fault[coroutine.running()]
    fault[coroutine.running()]=nil
    if last and last.reason==reason and last.guards==guardDepth()+1 then return last.origin end
end
local function advanceProcess(task,event)
    local ok,filter=resumeLua(task.thread,unpack(event,1,event.n))
    if not ok then
        local nested=fault[task.thread]
        local origin=nested and nested.guards==0 and nested.reason==filter and nested.origin or task.thread
        fault[coroutine.running()]={reason=filter,origin=origin}
        error(filter,0)
    end
    task.filter=type(filter)=="string" and filter or nil
    return coroutine.status(task.thread)=="dead"
end
local function parallelRun(any,...)
    local tasks={}
    local live=true
    local function spawn(fn,...)
        if not live then error("Cannot spawn new functions outside of waitForAll",2) end
        checkArg(1,fn,"function")
        tasks[#tasks+1]={index=#tasks+1,thread=coroutine.create(fn),screen=current,first=table.pack(...)}
    end
    local n=select("#",...)
    if n==0 then return 0 end
    for i=1,n do
        local fn=checkArg(i,select(i,...),"function")
        if any then spawn(fn) else spawn(fn,spawn) end
    end
    local parent=current
    local function run()
        local event=table.pack()
        while true do
            local remaining={}
            local i=1
            -- Children join this round after tasks which were already scheduled.
            while i<=#tasks do
                local task=tasks[i]
                local done=false
                if task.first or accepts(task.filter,event[1]) then
                    current=task.screen
                    done=advanceProcess(task,task.first or event)
                    task.first=nil
                    task.screen=current
                    current=parent
                    if done and any then return task.index end
                end
                if not done then remaining[#remaining+1]=task end
                i=i+1
            end
            if #remaining==0 then return end
            tasks=remaining
            event=table.pack(os.pullEventRaw())
        end
    end
    fault[coroutine.running()]=nil
    local ok,result=pcall(run)
    live=false
    current=parent
    if not ok then
        local last=fault[coroutine.running()]
        if last then last.guards=guardDepth() end
        error(result,0)
    end
    return result
end
function parallel.waitForAny(...) return parallelRun(true,...) end
function parallel.waitForAll(...) return parallelRun(false,...) end
