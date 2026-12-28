-- The world supplies results as plain bounded fields. Response and socket handles
-- exist only in this Lua environment and cannot be passed to another machine.
if select(10,...)~="false" then
    http={}
    local connections={}
    local incoming
    local function responseHeaders(a,start)
        local headers={}
        for i=start,a.n,2 do
            local key=a[i]:gsub("^%l",string.upper):gsub("-%l",string.upper)
            headers[key]=a[i+1]
        end
        return headers
    end
    local function socket(url,id,headers)
        local handle={}
        local closed=false
        connections[id]=function() closed=true end
        local function check() if closed then error("attempt to use a closed websocket",3) end end
        function handle.getResponseHeaders() return headers end
        function handle.send(data,binary)
            check()
            data=tostring(data)
            if #data>131072 then error("Message is too large",2) end
            checkArg(2,binary,"boolean","nil")
            rpc("web","send",id,data,not not binary)
        end
        function handle.receive(timeout)
            check()
            local timer=timeout~=nil and os.startTimer(finite(1,timeout))
            while true do
                local name,key,data,binary=os.pullEvent()
                if name=="timer" and timer and key==timer then return nil,"Timed out" end
                if key==url and id==incoming and (name=="websocket_closed" or name=="websocket_message") then
                    if timer then os.cancelTimer(timer) end
                    if name=="websocket_closed" then return nil,data or "Connection closed" end
                    return data,binary
                end
            end
        end
        function handle.close()
            if not closed then
                closed=true
                rpc("web","close",id)
            end
        end
        return handle
    end

    webEvent=function(a)
        local name,url=a[1],a[2]
        if name=="web_response" then
            local code,reason=tonumber(a[3]),a[4]
            local reply=byteHandle(url,bool(a[5]) and "rb" or "r",a[6])
            local headers=responseHeaders(a,7)
            function reply.getResponseCode() return code,reason end
            function reply.getResponseHeaders() return headers end
            if code<200 or code>=400 then return table.pack("http_failure",url,reason,reply) end
            return table.pack("http_success",url,reply)
        elseif name=="websocket_success" then
            return table.pack(name,url,socket(url,a[3],responseHeaders(a,4)))
        elseif name=="websocket_message" then
            incoming=a[5]
            return table.pack(name,url,a[3],bool(a[4]))
        elseif name=="websocket_closed" then
            incoming=a[5]
            if connections[incoming] then connections[incoming]() connections[incoming]=nil end
            return table.pack(name,url,a[3]~="" and a[3] or nil,tonumber(a[4]))
        end
        return a
    end

    local function check(url,preflight)
        checkArg(1,url,"string")
        if #url>2048 then return false,"URL malformed" end
        local ok,why=pcall(rpc,"web",preflight and "preflight" or "check",url)
        if ok then return true,why end
        return false,why
    end
    local function policy(reason)
        return reason=="Domain not permitted" or reason=="Web access disabled"
    end
    function http.checkURLAsync(url)
        local ok,why=check(url)
        if ok and why=="pending" then return true end
        if not ok and not policy(why) then return false,why end
        if ok then os.queueEvent("http_check",url,true)
        else os.queueEvent("http_check",url,false,why) end
        return true
    end
    function http.checkURL(url)
        local ok,why=http.checkURLAsync(url)
        if not ok then return false,why end
        while true do
            local _,which,allowed,err=os.pullEvent("http_check")
            if which==url then
                if allowed then return true end
                return false,err
            end
        end
    end

    local function field(opts,name,kind,optional)
        local value=opts[name]
        if type(value)~=kind and not (optional and value==nil) then
            error(("bad field '%s' (%s expected, got %s)"):format(name,kind,type(value)),4)
        end
    end
    local function options(kind,url,body,headers,binary)
        if type(url)~="table" then
            checkArg(1,url,"string")
            local index=kind=="get" or kind=="websocket"
            if not index then checkArg(2,body,"string",kind=="request" and "nil" or nil) end
            checkArg(index and 2 or 3,headers,"table","nil")
            checkArg(index and 3 or 4,binary,"boolean","nil")
            return {url=url,body=body,headers=headers,binary=binary}
        end
        field(url,"url","string")
        field(url,"headers","table",true)
        field(url,"timeout","number",true)
        if kind~="websocket" then
            field(url,"body",kind=="get" and "nil" or "string",kind=="request")
            field(url,"method","string",true)
            field(url,"binary","boolean",true)
            field(url,"redirect","boolean",true)
        end
        return url
    end
    local function submit(kind,url,body,headers,binary,async)
        local opts=options(kind,url,body,headers,binary)
        local ws=kind=="websocket"
        local method=ws and "GET" or (opts.method or (opts.body and "POST" or "GET")):upper()
        if method=="CONNECT" then error("Unsupported HTTP method",3) end
        if #method==0 or #method>32 or method:find("[^A-Z_-]") then error("Invalid HTTP method",3) end
        local timeout=opts.timeout or 30
        if not (timeout>=0 and timeout<=60) then error("timeout out of range ("..tostring(timeout)..")",3) end
        url=opts.url
        local data=ws and "" or opts.body or ""
        local args={ws and "websocket" or "request",url,timeout,method,data,not not opts.binary,opts.redirect~=false}
        if not ws and opts.pastebin then args[1]="paste" end
        local problem
        if #url>2048 then problem="URL malformed" end
        local size=0
        for name,value in pairs(opts.headers or {}) do
            if type(name)=="string" and type(value)=="string" then
                size=size+#name+#value
                if #args>=71 or size>8192 then problem="Invalid request headers" break end
                args[#args+1]=name
                args[#args+1]=value
            end
        end
        local ok,reason=false,problem
        if not problem then
            if #data>4194304 then
                -- Keep an oversized body out of the interpreter pipe.
                local allowed,err=check(url,true)
                reason=allowed and "Request body is too large" or err
            else
                ok,reason=pcall(rpc,"web",unpack(args))
            end
        end
        if ok then return url,true end
        if reason=="Too many websockets already open" or reason=="Too many ongoing HTTP requests"
            or reason=="Websocket connections are disabled" then
            error(reason,3)
        end
        if async then
            os.queueEvent(ws and "websocket_failure" or "http_failure",url,reason)
            if policy(reason) or reason=="Request body is too large" then return url,true end
        end
        return url,false,reason
    end
    local function waitFor(kind,url,ok,reason)
        local failure=nil
        if kind=="websocket" then failure=false end
        if not ok then return failure,reason end
        while true do
            local event,which,data,response=os.pullEvent()
            if which==url then
                if event==kind.."_success" then return data end
                if event==kind.."_failure" then return failure,data,response end
            end
        end
    end
    function http.request(url,body,headers,binary)
        local _,ok,err=submit("request",url,body,headers,binary,true)
        return ok,err
    end
    function http.get(url,headers,binary)
        return waitFor("http",submit("get",url,nil,headers,binary))
    end
    function http.post(url,body,headers,binary)
        return waitFor("http",submit("post",url,body,headers,binary))
    end
    function http.websocketAsync(url,headers)
        local _,ok,err=submit("websocket",url,nil,headers,nil,true)
        return ok,err
    end
    function http.websocket(url,headers)
        return waitFor("websocket",submit("websocket",url,nil,headers))
    end
end
