return function(title,path,contents,...)
    local env=setmetatable({arg={[0]=path,...}},{__index=_G})
    env.require,env.package=require("cc.require").make(env,fs.getDir(path))
    local exception=require("cc.internal.exception")
    local fn,err=load(contents,"@"..path,"t",env)
    if not fn then exception.report(err,nil,{[path]=contents},true) return false end
    local screen=term.current()
    local context={}
    local ok,message,thread=exception.try_scoped(context,fn,...)
    term.redirect(screen)
    if not ok then exception.report(message,thread,{[path]=contents},false,context.scope) end
    return ok
end
