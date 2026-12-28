-- Use the active terminal, including when redirected to a small display.
local function excerpt(context,message)
    local line,column=message.line or 1,message.column or 1
    if message.start_pos and context.get_pos then line,column=context.get_pos(message.start_pos) end
    local source=message.source or (context.get_line and context.get_line(line))
    if source and (source~="" or message.label) then
        local width=term.getSize()
        local gutter=tostring(line).." | "
        if #gutter+4>width then gutter="" end
        local room=math.max(1,width-#gutter)
        local start=math.max(1,math.min(column-math.floor(room*.6),#source-room+1))
        local shown=source:sub(start,start+room-1):gsub("%c"," ")
        print(gutter..shown)
        if message.column or message.start_pos then
            local pos=math.max(0,math.min(room-1,column-start))
            local indicator=(" "):rep(#gutter+pos)..("^"):rep(math.max(1,math.min(room-pos,message.length or 1)))
            if message.label and message.label~="" then indicator=indicator.." "..message.label end
            printError(indicator)
        end
    end
end
return function(context,message)
    if message.text then printError(message.text) end
    if message.spans then
        for _,span in ipairs(message.spans) do excerpt(context,span) end
    else excerpt(context,message) end
    if message.hint then print(message.hint) end
end
