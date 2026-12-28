local show=require("cc.internal.error_printer")
local hints=require("cc.internal.error_hints")
local barrier={}
local mt={__tostring=function(e) return tostring(e.message) end}
local function make_exception(message,thread)
    return setmetatable({message=message,thread=thread},mt)
end
local function can_wrap_errors(thread)
    return type(thread)=="thread" and coroutine.status(thread)~="dead"
end
local function wrap_error(err,thread)
    if type(err)=="string" and can_wrap_errors(thread) then return make_exception(err,thread) end
    return err
end
-- A caller using try() can request a source annotation after the failing
-- stack has unwound. Keep only the latest failure on that coroutine.
local recent=setmetatable({}, {__mode="k"})
local function attempt(context,func,...)
    local thread=coroutine.running()
    parallel.getErrorThread(nil)
    recent[thread]=nil
    local captured=context or {}
    local result=table.pack(xpcall(func,hints.handler(captured),...))
    if result[1] then return table.unpack(result,1,result.n) end
    local err=result[2]
    if not context and captured.scope then recent[thread]={message=err,scope=captured.scope} end
    if getmetatable(err)==mt then return false,err.message,err.thread end
    return false,err,parallel.getErrorThread(err) or thread
end
local function try(func,...) return attempt(nil,func,...) end
local function report(err,thread,source_map,syntax,scope)
    local text=tostring(err)
    local path,row=text:match("^(.-):(%d+):")
    local source=path and source_map and (source_map[path] or source_map["@"..path] or source_map["="..path])
    local saved=recent[thread]
    if saved and saved.message==err then
        scope=scope or saved.scope
        recent[thread]=nil
    end
    -- Prompt maps contain the unwrapped input. Locate the name within that
    -- line directly so a compiler prefix never shifts the visible caret.
    local annotated=type(source)=="table"
    if annotated then source=source.contents end
    if type(source)~="string" then printError(text) return end
    local detail
    if syntax then detail=require("cc.internal.syntax").inspect(source,text)
    else
        local n=tonumber(row)
        local i=1
        for j=2,n do
            local nextLine=source:find("\n",i,true)
            if not nextLine then printError(text) return end
            i=nextLine+1
        end
        local line=source:match("^[^\n]*",i)
        local word=text:match("'([%w_]+)'")
        detail={source=line,line=n,column=word and line:find(word,1,true),
            length=word and #word,hint=hints.get_tip(text,thread,0,line,scope)}
    end
    if not annotated then detail.text=text end
    show({},detail)
end
return {make_exception=make_exception,wrap_error=wrap_error,can_wrap_errors=can_wrap_errors,
    try_barrier=barrier,try=try,try_scoped=attempt,report=report}
