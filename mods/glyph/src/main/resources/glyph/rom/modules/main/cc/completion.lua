local c={}
function c.choice(text,choices,space)
    local results={}
    for _,v in ipairs(choices) do
        if v:sub(1,#text)==text and (space or #v>#text) then
            results[#results+1]=v:sub(#text+1)..(space and " " or "")
        end
    end
    return results
end
function c.peripheral(text,space) return c.choice(text,peripheral.getNames(),space) end
function c.side(text,space) return c.choice(text,rs.getSides(),space) end
function c.setting(text,space) return c.choice(text,settings.getNames(),space) end
function c.command(text,space) return c.choice(text,commands and commands.list() or {},space) end
return c
