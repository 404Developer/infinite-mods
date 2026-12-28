package com.hytaleinfinite.selftest;

/** Sample boundaries and silence in the two WAV encodings accepted by the Chime. */
final class GlyphWaveTests {
    private GlyphWaveTests() {}

    static final String SCRIPT="""
        local reader=require("glyph.audio").reader
        local char=string.char
        local function word(n) return char(n%256,math.floor(n/256)%256) end
        local function size(n) return word(n)..word(math.floor(n/65536)) end
        local function chunk(tag,s) return tag..size(#s)..s..char(0):rep(#s%2) end
        local function wave(fmt,data,fact)
            local body="WAVE"..chunk("JUNK","odd")..chunk("fmt ",fmt)..(fact or "")
                ..chunk("data",data)..chunk("LIST","tail")
            return "RIFF"..size(#body)..body
        end
        local function readOne(bytes)
            fs.writeFile("signal.wav",bytes)
            local h=assert(fs.open("signal.wav","rb"))
            local ok,nextBuffer=pcall(reader,h,"signal.wav")
            if not ok then h.close() return nil,nextBuffer end
            local values=nextBuffer()
            assert(not nextBuffer())
            h.close()
            return values
        end
        local pcm=word(1)..word(1)..size(48000)..size(48000)..word(1)..word(8)
        local sample=char(0,1,127,128,129,254,255)
        local blob=wave(pcm,sample)
        local values=assert(readOne(blob))
        assert(table.concat(values,",")=="-128,-127,-1,0,1,126,127")
        assert(not readOne(blob:sub(1,-8)))
        assert(not readOne("not audio"))
        assert(not readOne(wave(word(1)..word(2)..pcm:sub(5),sample)))
        assert(not readOne(wave(pcm:sub(1,4)..size(44100)..pcm:sub(9),sample)))
        assert(not readOne(wave(pcm:sub(1,14)..word(16),sample)))
        local packed=word(65534)..word(1)..size(48000)..size(6000)..word(1)..word(1)
            ..word(22)..word(1)..size(4)..char(58,193,250,56,129,29,67,97,164,13,206,83,202,96,124,209)
        assert(not readOne(wave(packed:sub(1,39)..char(0),sample)))
        local bits=char(170):rep(500)
        local wrapped=wave(packed,bits,chunk("fact",size(3997)))
        local decoded=assert(readOne(wrapped))
        local expected=require("cc.audio.dfpwm").decode(bits)
        assert(#decoded==3997)
        for i,s in ipairs(decoded) do assert(s==expected[i]) end
        -- The Disk Dock also has playAudio. Neither it nor a missing side should
        -- cause a fallback to the nearby Chime.
        for _,side in ipairs({"left","missing"}) do
            local ok,why=pcall(shell.run,"speaker play signal.wav "..side)
            assert(not ok and why:find("Attach a Chime",1,true))
        end
        print("wav samples ok")
        for _,data in ipairs({wrapped,wave(pcm,char(128):rep(6001))}) do
            fs.writeFile("signal.wav",data)
            assert(shell.run("speaker play signal.wav right"))
            local _,side=os.pullEvent("speaker_audio_empty")
            assert(side=="right")
        end
        print("wav stream ok")
        """;
}
