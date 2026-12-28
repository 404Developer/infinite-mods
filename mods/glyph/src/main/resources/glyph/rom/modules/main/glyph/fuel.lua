-- The shell scans occupied slots from 1. Mining programs need their original
-- selection back, so they use a circular search starting at that slot.
return function(limit,fromFirst)
    local start=turtle.getFuelLevel()
    if start=="unlimited" then return false,start end
    local first=fromFirst and 1 or turtle.getSelectedSlot()
    local max,level=turtle.getFuelLimit(),start
    for step=0,15 do
        if limit<=0 or level>=max then break end
        local slot=(first-1+step)%16+1
        local before=turtle.getItemCount(slot)
        if before>0 then
            turtle.select(slot)
            local value=turtle.getFuelValue and turtle.getFuelValue(slot)
            local take=math.min(before,limit)
            if (not value or value>0) and turtle.refuel(take)~=false then
                local after=turtle.getFuelLevel()
                -- A spent canister can replace the full one in the same slot.
                -- Even a partial fill at the tank limit consumes the last item.
                local used=value and math.ceil((after-level)/value) or before-turtle.getItemCount(slot)
                limit=limit-math.max(0,math.min(used,take))
                level=after
            end
        end
    end
    if not fromFirst then turtle.select(first) end
    return level>start,level,level>=max
end
