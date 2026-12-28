package com.hytaleinfinite.selftest;

/** Lua entry points, checked on the actual objects in the workshop. A function being
 * present is only a signature check. The calling programs exercise its behaviour. */
final class GlyphContracts {
    private GlyphContracts() {}

    private static String methods(String kind) {
        return switch (kind) {
            case "Globals" -> "write print printError read sleep";
            case "Colors" -> "combine subtract test packRGB unpackRGB rgb8 toBlit fromBlit";
            case "Disk" -> "isPresent getLabel setLabel hasData getMountPath hasAudio getAudioTitle playAudio stopAudio eject getID";
            case "Files" -> "complete find isDriveRoot";
            case "Gps" -> "locate";
            case "Help" -> "path setPath lookup topics completeTopic";
            case "Web" -> "get post request checkURLAsync checkURL websocketAsync websocket";
            case "IO" -> "close flush input lines open output read type write";
            case "Keys" -> "getName";
            case "Paint" -> "parseImage loadImage drawPixel drawLine drawBox drawFilledBox drawImage";
            case "Parallel" -> "waitForAny waitForAll";
            case "Peripheral" -> "getNames getName wrap find";
            case "Rednet" -> "open close isOpen send broadcast receive host unhost lookup run";
            case "Settings" -> "define undefine set get getDetails unset clear getNames load save";
            case "Redirect" -> "redirect current native";
            case "Text" -> "slowWrite slowPrint formatTime pagedPrint tabulate pagedTabulate serialize serialise unserialize unserialise serializeJSON serialiseJSON unserializeJSON unserialiseJSON urlEncode complete";
            case "Vectors" -> "new";
            case "Window" -> "create";
            case "System" -> "version sleep pullEvent pullEventRaw run loadAPI unloadAPI";
            case "Multi" -> "getFocus setFocus getTitle setTitle getCurrent launch getCount";
            case "Shell" -> "execute run exit dir setDir path setPath resolve resolveProgram programs complete completeProgram setCompletionFunction getCompletionInfo getRunningProgram setAlias clearAlias aliases openTab switchTab";
            case "Codec" -> "make_encoder make_decoder decode encode";
            case "Base64" -> "encode decode";
            case "Completion" -> "choice peripheral side setting command";
            case "Expect" -> "expect field range";
            case "Nft" -> "parse load draw";
            case "Pretty" -> "text concat nest group write print render pretty pretty_print";
            case "Require" -> "make";
            case "ShellCompletion" -> "file dir dirOrFile program programWithArgs build";
            case "Strings" -> "wrap ensure_width split";
            case "CommandAPI" -> "exec execAsync list getDimension getBlockPosition getBlockInfos getBlockInfo"+" "+
                "getEntities";
            case "ComputerPeripheral" -> "turnOn shutdown reboot getID isOn getLabel";
            case "CommandBlockPeripheral" -> "getCommand setCommand runCommand";
            case "DiskDrivePeripheral" -> "isDiskPresent getDiskLabel setDiskLabel hasData getMountPath hasAudio getAudioTitle"+" "+
                "playAudio stopAudio ejectDisk getDiskID";
            case "AbstractEnergyMethods" -> "getEnergy getEnergyCapacity";
            case "AbstractFluidMethods" -> "tanks pushFluid pullFluid";
            case "AbstractInventoryMethods" -> "size list getItemDetail getItemLimit pushItems pullItems";
            case "ModemPeripheral" -> "open isOpen close closeAll transmit isWireless";
            case "WiredModemPeripheral" -> "getNamesRemote isPresentRemote getTypeRemote hasTypeRemote getMethodsRemote callRemote"+" "+
                "getNameLocal";
            case "MonitorPeripheral" -> "setTextScale getTextScale";
            case "PrinterPeripheral" -> "write getCursorPos setCursorPos getPageSize newPage endPage setPageTitle getInkLevel"+" "+
                "getPaperLevel";
            case "SpeakerPeripheral" -> "playNote playSound playAudio stop";
            case "PocketAPI" -> "equipBack unequipBack";
            case "TurtleAPI" -> "forward back up down turnLeft turnRight dig digUp digDown place placeUp placeDown drop"+" "+
                "dropUp dropDown select getItemCount getItemSpace detect detectUp detectDown compare"+" "+
                "compareUp compareDown attack attackUp attackDown suck suckUp suckDown getFuelLevel"+" "+
                "refuel compareTo transferTo getSelectedSlot getFuelLimit equipLeft equipRight"+" "+
                "getEquippedLeft getEquippedRight inspect inspectUp inspectDown getItemDetail";
            case "CraftingTablePeripheral" -> "craft";
            case "TurtleStorage" -> "size list getItemDetail pushItems pullItems";
            case "FSAPI" -> "list combine getName getDir getSize exists isDir isReadOnly makeDir move copy delete"+" "+
                "open getDrive getFreeSpace getCapacity attributes";
            case "AbstractHandle" -> "close";
            case "ReadHandle" -> "read readAll readLine seek";
            case "ReadWriteHandle" -> "read readAll readLine seek write writeLine flush";
            case "WriteHandle" -> "write writeLine flush seek";
            case "HttpResponseHandle" -> "getResponseCode getResponseHeaders";
            case "WebsocketHandle" -> "receive send close getResponseHeaders";
            case "HTTPAPI" -> "request checkURL websocket";
            case "OSAPI" -> "queueEvent startTimer cancelTimer setAlarm cancelAlarm shutdown reboot"+" "+
                "getComputerID,computerID getComputerLabel,computerLabel setComputerLabel clock time day"+" "+
                "epoch date";
            case "PeripheralAPI" -> "isPresent getType hasType getMethods call";
            case "RedstoneAPI" -> "getSides";
            case "RedstoneMethods" -> "setOutput getOutput getInput setAnalogOutput,setAnalogueOutput"+" "+
                "getAnalogOutput,getAnalogueOutput getAnalogInput,getAnalogueInput setBundledOutput"+" "+
                "getBundledOutput getBundledInput testBundledInput";
            case "TermAPI" -> "nativePaletteColour,nativePaletteColor";
            case "TermMethods" -> "write scroll getCursorPos setCursorPos getCursorBlink setCursorBlink getSize clear"+" "+
                "clearLine getTextColour,getTextColor setTextColour,setTextColor"+" "+
                "getBackgroundColour,getBackgroundColor setBackgroundColour,setBackgroundColor"+" "+
                "isColour,isColor blit setPaletteColour,setPaletteColor getPaletteColour,getPaletteColor";
            case "TransferredFile" -> "getName";
            case "TransferredFiles" -> "getFiles";
            default -> throw new IllegalArgumentException(kind);
        };
    }

    private static String paths(String kind) {
        return switch (kind) {
            case "internal" -> "modules/main/cc/internal/edit_runner.lua modules/main/cc/internal/error_hints.lua "+
                "modules/main/cc/internal/error_printer.lua modules/main/cc/internal/event.lua "+
                "modules/main/cc/internal/exception.lua modules/main/cc/internal/import.lua "+
                "modules/main/cc/internal/json.lua modules/main/cc/internal/menu.lua "+
                "modules/main/cc/internal/snbt.lua modules/main/cc/internal/syntax/errors.lua "+
                "modules/main/cc/internal/syntax/init.lua modules/main/cc/internal/syntax/lexer.lua "+
                "modules/main/cc/internal/syntax/parser.lua modules/main/cc/internal/tiny_require.lua";
            case "regular" -> "apis/colors.lua apis/colours.lua apis/disk.lua apis/fs.lua apis/gps.lua apis/help.lua"+" "+
                "apis/http/http.lua apis/io.lua apis/keys.lua apis/paintutils.lua apis/parallel.lua"+" "+
                "apis/peripheral.lua apis/rednet.lua apis/settings.lua apis/term.lua apis/textutils.lua"+" "+
                "apis/vector.lua apis/window.lua modules/main/cc/audio/dfpwm.lua"+" "+
                "modules/main/cc/base64.lua modules/main/cc/completion.lua modules/main/cc/expect.lua"+" "+
                "modules/main/cc/image/nft.lua modules/main/cc/pretty.lua modules/main/cc/require.lua"+" "+
                "modules/main/cc/shell/completion.lua modules/main/cc/strings.lua programs/about.lua"+" "+
                "programs/alias.lua programs/apis.lua programs/cd.lua programs/clear.lua"+" "+
                "programs/copy.lua programs/delete.lua programs/drive.lua programs/edit.lua"+" "+
                "programs/eject.lua programs/exit.lua programs/fun/adventure.lua programs/fun/dj.lua"+" "+
                "programs/fun/hello.lua programs/fun/speaker.lua programs/fun/worm.lua programs/gps.lua"+" "+
                "programs/help.lua programs/http/pastebin.lua programs/http/wget.lua programs/id.lua"+" "+
                "programs/import.lua programs/label.lua programs/list.lua programs/lua.lua"+" "+
                "programs/mkdir.lua programs/monitor.lua programs/motd.lua programs/move.lua"+" "+
                "programs/peripherals.lua programs/programs.lua programs/reboot.lua"+" "+
                "programs/rednet/chat.lua programs/rednet/repeat.lua programs/redstone.lua"+" "+
                "programs/rename.lua programs/set.lua programs/shell.lua programs/shutdown.lua"+" "+
                "programs/time.lua programs/type.lua startup.lua";
            case "rover" -> "apis/turtle/turtle.lua programs/turtle/craft.lua programs/turtle/dance.lua"+" "+
                "programs/turtle/equip.lua programs/turtle/excavate.lua programs/turtle/go.lua"+" "+
                "programs/turtle/refuel.lua programs/turtle/tunnel.lua programs/turtle/turn.lua"+" "+
                "programs/turtle/unequip.lua";
            case "pocket" -> "programs/pocket/equip.lua programs/pocket/falling.lua programs/pocket/unequip.lua";
            case "advanced" -> "programs/advanced/bg.lua programs/advanced/fg.lua programs/advanced/multishell.lua"+" "+
                "programs/fun/advanced/paint.lua programs/fun/advanced/redirection.lua";
            case "runic" -> "apis/command/commands.lua programs/command/commands.lua programs/command/exec.lua";
            default -> throw new IllegalArgumentException(kind);
        };
    }

    // Each script gets only its own assertions. No test helpers are installed in the ROM.
    static String script(String lua) {
        if (!lua.contains("-- exports ") && !lua.contains("-- rom ")) return lua;
        var source=new StringBuilder();
        for (String row:lua.split("\\n")) {
            String directive=row.strip();
            if (directive.startsWith("-- exports ")) {
                String[] parts=directive.split(" +",4);
                source.append("do local target=").append(parts[3])
                    .append(" for fn in string.gmatch('").append(methods(parts[2]))
                    .append("','[^,%s]+') do assert(target and type(target[fn])=='function','")
                    .append(parts[2]).append(".'..fn) end end\n");
            } else if (directive.startsWith("-- rom ")) {
                for (String group:directive.substring(7).split(" ")) {
                    source.append("for file in string.gmatch('").append(paths(group))
                        .append("','%S+') do local path='rom/'..file ")
                        .append("local run,err=loadfile(path) assert(run,path..' '..tostring(err)) end\n");
                }
            } else source.append(row).append('\n');
        }
        return source.toString();
    }
}
