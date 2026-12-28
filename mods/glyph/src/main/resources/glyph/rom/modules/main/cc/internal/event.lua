-- When a key acts as a shortcut, drop its paired character if one follows.
local function discard_char()
    local timer=os.startTimer(0)
    repeat
        local kind,value=os.pullEvent()
        if kind=="timer" and value==timer then return end
    until kind=="char" or kind=="key" or kind=="key_up"
    os.cancelTimer(timer)
end
return {discard_char=discard_char}
