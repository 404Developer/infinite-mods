do
    local days=names("Sunday Monday Tuesday Wednesday Thursday Friday Saturday")
    local months=names("January February March April May June July August September October November December")
    local fmt=string.format
    local function two(n) return fmt("%02d",n) end
    local function timestamp(seconds)
        if seconds==nil then return nil end
        return (math.modf(finite(2,seconds)))
    end
    function os.zone(seconds)
        if seconds~=nil then finite(1,seconds) end
        local record={rpc("date","local",timestamp(seconds))}
        return record[10],record[11]
    end
    function os.date(pattern,seconds)
        if pattern==nil then pattern="%c" else checkArg(1,pattern,"string") end
        local utc=pattern:sub(1,1)=="!"
        if utc then pattern=pattern:sub(2) end
        local record={rpc("date",utc and "utc" or "local",timestamp(seconds))}
        local year,month,day,h,m,s,w,y=numeric(unpack(record,1,8))
        if pattern=="*t" then
            return {year=year,month=month,day=day,hour=h,min=m,sec=s,wday=w,yday=y,isdst=bool(record[9])}
        end
        local yearShort=two(year%100)
        local twelve=two((h+11)%12+1)
        local clock=two(h)..":"..two(m)..":"..two(s)
        local date=two(month).."/"..two(day).."/"..yearShort
        local half=h<12 and "AM" or "PM"
        local mon,weekday=months[month],days[w]
        local terms={a=weekday:sub(1,3),A=weekday,b=mon:sub(1,3),B=mon,C=two(math.floor(year/100)%100),
            d=two(day),D=date,e=fmt("%2d",day),F=fmt("%d-%02d-%02d",year,month,day),g=two(tonumber(record[13])%100),
            G=record[13],h=mon:sub(1,3),H=two(h),I=twelve,j=fmt("%03d",y),m=two(month),M=two(m),n="\n",
            p=half,r=twelve..":"..two(m)..":"..two(s).." "..half,R=two(h)..":"..two(m),S=two(s),t="\t",
            T=clock,u=tostring((w+5)%7+1),U=two(math.ceil(y/7)),V=two(tonumber(record[12])),
            w=tostring(w-1),W=two(tonumber(record[14])),x=date,X=clock,y=yearShort,Y=fmt("%d",year),
            z=record[11],Z=record[15],["%"]="%"}
        terms.c=terms.a.." "..terms.b.." "..terms.e.." "..clock.." "..terms.Y
        local result=pattern:gsub("%%(.?)",function(k)
            if k=="" then return "" end
            if not terms[k] then error("bad argument #1: invalid conversion specifier '%"..k.."'",0) end
            return terms[k]
        end)
        return result
    end
    local hours=os.time
    function os.time(value)
        if type(value)~="table" then return hours(value) end
        local function field(k,fallback)
            local n=value[k]
            if type(n)=="number" then return (math.modf(finite(1,n))) end
            if fallback then return fallback end
            error('field "'..k..'" missing in date table',0)
        end
        if value.isdst~=nil and type(value.isdst)~="boolean" then error('field "isdst" missing in date table',0) end
        return tonumber(rpc("timestamp",field("year"),field("month"),field("day"),
            field("hour",12),field("min",0),field("sec",0),value.isdst))
    end
    function os.difftime(later,earlier) return later-earlier end
end
