local function create(items)
    return {items=items,selected=1,regions={}}
end
local function label(entry)
    if type(entry)=="string" then return entry end
    return entry.label or entry.text or entry.name or entry[1] or "?"
end
local function draw(menu)
    local w,h=term.getSize()
    local x,y=term.getCursorPos()
    local text,back=term.getTextColor(),term.getBackgroundColor()
    local offset,total=1,0
    for _,entry in ipairs(menu.items) do total=total+#label(entry)+2 end
    local compact=total>w
    local short=total-#menu.items-1>w
    menu.regions={}
    for i,item in ipairs(menu.items) do
        local s=label(item)
        if short then s=s:sub(1,math.max(1,math.floor(w/#menu.items)-1)) end
        if not compact then s=" "..s.." "
        elseif i<#menu.items then s=s.." " end
        if i==menu.selected then term.setTextColor(back) term.setBackgroundColor(text)
        else term.setTextColor(text) term.setBackgroundColor(back) end
        term.setCursorPos(offset,h)
        term.write(s:sub(1,math.max(0,w-offset+1)))
        menu.regions[i]={offset,offset+#s-1,h}
        offset=offset+#s
    end
    term.setTextColor(text)
    term.setBackgroundColor(back)
    term.setCursorPos(x,y)
end
local function handle_index(menu,event,key,x,y)
    local n=#menu.items
    if n==0 then return end
    if event=="key" then
        if key==keys.left or key==keys.up then menu.selected=(menu.selected-2)%n+1
        elseif key==keys.right or key==keys.down then menu.selected=menu.selected%n+1
        elseif key==keys.enter or key==keys.numPadEnter then return menu.selected
        elseif key==keys.escape or key==keys.leftCtrl or key==keys.rightCtrl then return false end
    elseif event=="mouse_click" and key==1 then
        if y~=select(2,term.getSize()) then return false end
        for i,region in ipairs(menu.regions) do
            if x>=region[1] and x<=region[2] and y==region[3] then menu.selected=i return i end
        end
    elseif event=="char" then
        for i,item in ipairs(menu.items) do
            if label(item):sub(1,1):lower()==key:lower() then menu.selected=i return i end
        end
    end
end
-- A menu returns its selected entry, which callers can use as a command.
-- The index is also useful to callers with duplicate captions.
local function handle_event(menu,...)
    local i=handle_index(menu,...)
    if i then return menu.items[i] end
    return i
end
return {create=create,draw=draw,handle_event=handle_event,handle_index=handle_index}
