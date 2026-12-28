-- DFPWM1a. State belongs to one stream and survives chunk boundaries.
local floor=math.floor
local function predictor()
    local level,gain,last=0,0,0
    return function(bit)
        local target=bit==0 and -128 or 127
        local step=floor((gain*(target-level)+512)/1024)
        if step==0 and target~=level then step=target>level and 1 or -1 end
        local before=level
        level=level+step
        local flipped=last~=bit
        gain=math.max(8,math.min(1023,gain+(flipped and -1 or 1)))
        last=bit
        return level,flipped and floor((before+level+1)/2) or level
    end
end
local function make_decoder()
    local step,filtered=predictor(),0
    return function(bytes)
        local out={}
        for i=1,#bytes do
            local b=bytes:byte(i)
            for j=1,8 do
                local _,sample=step(b%2)
                filtered=filtered+floor(((sample-filtered)*140+128)/256)
                out[#out+1]=filtered
                b=floor(b/2)
            end
        end
        return out
    end
end
local function make_encoder()
    local step,level=predictor(),0
    return function(samples)
        local out={}
        for i=1,#samples,8 do
            local b,place=0,1
            for j=i,i+7 do
                local n=samples[j] or 0
                assert(n>=-128 and n<=127,"Expected signed byte samples")
                local bit=(n>level or n==127) and 1 or 0
                b=b+bit*place
                place=place*2
                level=step(bit)
            end
            out[#out+1]=string.char(b)
        end
        return table.concat(out)
    end
end
return {make_encoder=make_encoder,make_decoder=make_decoder,
    encode=function(samples) return make_encoder()(samples) end,
    decode=function(bytes) return make_decoder()(bytes) end}
