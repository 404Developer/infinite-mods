-- A Chime accepts signed 48 kHz samples. Keep the decoder alive between
-- buffers and keep RIFF metadata, chunk padding and trailing tags out of it.
local dfpwm=require("cc.audio.dfpwm")
local function le16(s,i)
    local a,b=s:byte(i,i+1)
    return a+256*b
end
local function le32(s,i)
    return le16(s,i)+65536*le16(s,i+2)
end
local function pcm(bytes)
    local samples={}
    for i=1,#bytes do samples[i]=bytes:byte(i)-128 end
    return samples
end

-- WAVE_FORMAT_EXTENSIBLE subtypes in on-disk byte order.
local pcmId=string.char(1,0,0,0,0,0,16,0,128,0,0,170,0,56,155,113)
local dfpwmId=string.char(58,193,250,56,129,29,67,97,164,13,206,83,202,96,124,209)
local function encoding(fmt,size)
    assert(#fmt>=16,"Incomplete WAV format")
    assert(le16(fmt,3)==1 and le32(fmt,5)==48000,"WAV must be mono at 48000 Hz")
    local tag,bits=le16(fmt,1),le16(fmt,15)
    if tag==65534 then
        assert(#fmt>=40 and le16(fmt,17)>=22 and le16(fmt,17)+18<=size,"Incomplete WAV extension")
        local id=fmt:sub(25,40)
        if id==dfpwmId then return dfpwm.make_decoder() end
        if id==pcmId then tag=1 end
    end
    assert(tag==1 and bits==8 and le16(fmt,13)==1,"WAV must contain 8-bit PCM or DFPWM")
    return pcm
end

-- Read from an open binary file. The caller owns the handle, including on error.
local function reader(file,path)
    local size=file.seek("end")
    file.seek("set",0)
    local function read(n)
        local bytes=file.read(n)
        assert(bytes and #bytes==n,"Truncated audio file")
        return bytes
    end
    local head=file.read(12) or ""
    -- A bad download or a different container is not a raw DFPWM stream.
    local signature=head:sub(1,4)
    local kind=({OggS="Ogg",fLaC="FLAC"})[signature]
    if head:sub(1,3)=="ID3" then kind="MP3" end
    if signature:lower()=="<!do" or signature:lower()=="<htm" then kind="HTML" end
    if file.getResponseHeaders then
        local headers=file.getResponseHeaders()
        if (headers["Content-Type"] or ""):lower():find("^text/html") then kind="HTML" end
    end
    if kind then return nil,kind end
    local decode,remaining,frames
    if head:sub(1,4)=="RIFF" and head:sub(9,12)=="WAVE" then
        local finish=le32(head,5)
        finish=finish==4294967295 and size or finish+8
        assert(finish<=size,"Truncated WAV file")
        while file.seek()+8<=finish do
            local header=read(8)
            local kind,n=header:sub(1,4),le32(header,5)
            local start=file.seek()
            if kind=="data" and n==4294967295 then n=finish-start end
            assert(start+n<=finish,"Truncated WAV chunk")
            if kind=="data" then
                assert(decode,"Missing WAV format")
                remaining=n
                break
            elseif kind=="fmt " then
                decode=encoding(read(math.min(n,40)),n)
            elseif kind=="fact" and n>=4 then
                frames=le32(read(4),1)
            end
            file.seek("set",start+n+n%2)
        end
        assert(remaining,"Missing WAV data")
    else
        assert(not path:lower():match("%.wave?$"),"Invalid WAV header")
        file.seek("set",0)
        remaining,decode=size,dfpwm.make_decoder()
    end
    -- A final DFPWM byte can contain up to seven padding bits.
    local samples=remaining*(decode==pcm and 1 or 8)
    if decode~=pcm and frames and frames>samples-8 and frames>0 and frames<samples then samples=frames end
    return function()
        if remaining==0 then return end
        local n=math.min(remaining,decode==pcm and 65536 or 8192)
        local batch=decode(read(n))
        remaining=remaining-n
        for i=#batch,samples+1,-1 do batch[i]=nil end
        samples=samples-#batch
        return batch
    end
end
return {reader=reader}
