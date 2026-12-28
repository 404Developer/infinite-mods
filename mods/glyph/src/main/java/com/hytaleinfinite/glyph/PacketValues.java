package com.hytaleinfinite.glyph;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import org.squiddev.cobalt.*;
import static org.squiddev.cobalt.Constants.*;
import static org.squiddev.cobalt.ValueFactory.valueOf;

/** A data-only snapshot for modem and rednet messages. Tables appear once, in
 * discovery order. Sending and receiving both use a work list, not recursion.
 * No Lua source, functions, metatables or Java objects cross the radio. */
final class PacketValues {
    private static final int END=0, NO=1, YES=2, DOUBLE=3, STRING=4, TABLE=5, SHORT=6;
    private final ArrayList<LuaTable> tables=new ArrayList<>();
    private final IdentityHashMap<LuaTable,Integer> ids=new IdentityHashMap<>();
    private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
    private final DataOutputStream out=new DataOutputStream(bytes);

    private static boolean supported(LuaValue v) {
        return switch (v.type()) {
            case TBOOLEAN,TINT,TNUMBER,TSTRING,TTABLE -> true;
            default -> false;
        };
    }

    static LuaValue encode(LuaValue root) throws LuaError {
        var writer=new PacketValues();
        try {
            writer.put(root);
            for (int n=0;n<writer.tables.size();n++) {
                var table=writer.tables.get(n);
                LuaValue key=NIL;
                while (true) {
                    var pair=table.next(key);
                    key=pair.first();
                    if (key.isNil()) break;
                    var value=pair.arg(2);
                    if (!supported(key) || !supported(value)) continue;
                    writer.put(key);
                    writer.put(value);
                }
                writer.put(NIL);
            }
        } catch (IOException e) {
            throw new LuaError("Cannot encode packet");
        }
        return valueOf(writer.bytes.toByteArray());
    }

    private void put(LuaValue v) throws IOException,LuaError {
        switch (v.type()) {
            case TBOOLEAN -> out.writeByte(v.toBoolean()?YES:NO);
            case TINT,TNUMBER -> {
                double value=v.toDouble();
                if (value>0 && value<=65535 && value==(int)value) {
                    out.writeByte(SHORT);
                    out.writeShort((int)value);
                } else {
                    out.writeByte(DOUBLE);
                    out.writeDouble(value);
                }
            }
            case TSTRING -> {
                var s=(LuaString)v;
                if (s.length()>Wire.PACKET_BYTES-bytes.size()-5) throw new LuaError("Message too large");
                out.writeByte(STRING);
                out.writeInt(s.length());
                s.write(bytes);
            }
            case TTABLE -> {
                var table=(LuaTable)v;
                Integer id=ids.get(table);
                if (id==null) {
                    id=tables.size();
                    if (id>65535) throw new LuaError("Message too large");
                    ids.put(table,id);
                    tables.add(table);
                }
                out.writeByte(TABLE);
                out.writeShort(id);
            }
            default -> out.writeByte(END);
        }
        if (bytes.size()>Wire.PACKET_BYTES) throw new LuaError("Message too large");
    }

    static LuaValue decode(LuaValue value) throws LuaError {
        if (!(value instanceof LuaString s) || s.length()>Wire.PACKET_BYTES) return NIL;
        byte[] data=new byte[s.length()];
        s.copyTo(data,0);
        var in=ByteBuffer.wrap(data);
        var refs=new ArrayList<LuaTable>();
        try {
            var root=get(in,refs);
            for (int n=0;n<refs.size();n++) {
                var table=refs.get(n);
                while (true) {
                    var key=get(in,refs);
                    if (key.isNil()) break;
                    var entry=get(in,refs);
                    if (entry.isNil()) return NIL;
                    table.rawset(key,entry);
                }
            }
            return in.hasRemaining()?NIL:root;
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            return NIL;
        }
    }

    private static LuaValue get(ByteBuffer in,ArrayList<LuaTable> refs) {
        return switch (in.get()) {
            case END -> NIL;
            case NO -> FALSE;
            case YES -> TRUE;
            case SHORT -> valueOf(Short.toUnsignedInt(in.getShort()));
            case DOUBLE -> valueOf(in.getDouble());
            case STRING -> {
                int length=in.getInt();
                if (length<0 || length>in.remaining()) throw new IllegalArgumentException();
                byte[] bytes=new byte[length];
                in.get(bytes);
                yield valueOf(bytes);
            }
            case TABLE -> {
                int id=Short.toUnsignedInt(in.getShort());
                if (id>refs.size()) throw new IllegalArgumentException();
                if (id==refs.size()) refs.add(new LuaTable());
                yield refs.get(id);
            }
            default -> throw new IllegalArgumentException();
        };
    }
}
