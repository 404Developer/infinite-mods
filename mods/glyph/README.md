# Infinite Glyph

Program a workshop in Lua. A terminal can read a chest, send a signal, print a page or run a display. A Rover can carry the program into the world.

[Infinite 0.9.0](https://github.com/404Developer/infinite-mods/releases/tag/v0.9.0) ships in Hytale: Infinite pack 0.0.10. For manual installation, use Infinite API 0.9.0 with Glyph. Add Signals for wired circuits and bundled channels.

## Your first workshop

1. At the Workbench, open **Tinkering**. Craft two Logic Cores from two copper bars and one cyan crystal.
2. Combine one core, three iron bars and another cyan crystal to make a **Terminal**.
3. Place it, leave the front clear and press **F**. At the `>` prompt, type `lua print("Hello!")` and press **Enter**.
4. Type `programs` to list available commands. Place a **Display** against the side of your Terminal and try `peripherals`.
5. Type `edit startup.lua` and press **Enter**. Paste this program into the editor, choose **Save**, then type `reboot`. Open the Display with **F** to read the result.

```lua
local panel = assert(peripheral.find("monitor"), "Attach a display")
panel.setTextScale(0.5)
panel.clear()
panel.setCursorPos(1, 1)
panel.write("Workshop online")
```

**Esc** leaves the computer. Click beside `>` to resume typing. **Copy** opens a snapshot of the visible screen so you can select text and press **Ctrl+C**. **Tools** opens the workbench. Choose **Terminal** to return. The same keyboard works on Rovers, held Pockets and Pockets on Script Stands. On a Rover, choose **Cargo** to open its inventory.

In the workbench, **Run** uses the editor contents. **Send** submits a command or answers a program. **Stop** requests termination. A saved `startup.lua` runs from the beginning on the next boot. Put a Disk in an adjacent Disk Dock and use a path such as `disk/hello.lua` to save or load a file on that disk.

On boot, the Terminal switch presses in, both lamps rise in turn and the side vents open briefly. On the Runic Terminal the top seal also spins. Wait for the prompt before typing.

## Leave a program running

New Terminals and Gilded Terminals start when you place them. To check an existing computer or Rover, open **Tools**. The operator can switch between **Auto-start on** and **Auto-start off**. An enabled machine starts when its area loads after a restart. **Power** turns it off for the current load. For a lasting shutdown, turn Auto-start off before using Power. A running machine still resumes on the next load. Its startup program runs from the beginning. The computer does not keep its area loaded.

A Pocket has its own drive. Type `ls` to see that machine's files. Two radios let programs exchange messages. To copy a file directly, insert the Pocket in a Disk Dock beside a Terminal, check `ls disk` and use `copy hello.lua disk/hello.lua`. Take the Pocket out and run `cat hello.lua` on it. With several mounts, use the path reported by the Dock.

## Paste a whole program

Type `cat > test.lua` and press **Enter**. In the large editor press **Ctrl+V**, review your text, then choose **Save**. At the prompt type `test` to run it. Use `cat test.lua` to read it back, `edit test.lua` to change it, or `cat >> test.lua` to append exactly the text you enter. Choose **Save** to write your changes. **Back** asks before discarding changes. **Esc** and **X** discard the draft and leave the computer.

The large editor accepts up to 512 KiB of Latin-1 text per draft. Drive quotas and protected files still apply. Use `edit --classic test.lua` for the Lua editor, or `edit --page test.lua` for the paged workbench. The command prompt accepts one line at a time.

## In-game keyboard and history

Look at a placed Terminal within four blocks and press **F**. This range also applies in Creative. The screen opens over your current view. Your character stays where you put them and keeps facing the same way.

Start typing at the `>` prompt. The game draws your command as you type. Completion, history and output come from the server. If typing loses focus, click beside the prompt. **Esc** leaves the computer. You can also click **Esc** at the bottom right.

If you can see the block's glass, choose **Hide UI** to keep typing while you look at the block. Click the center of your view to show the overlay again. **F** always opens with the overlay visible. These controls are the same in single-player and multiplayer. No special startup options are needed.

Press **Tab** to complete a suggestion or click the suggestion at the bottom left. Use **Up** and **Down** for command history and **Left** and **Right** to edit within a line. **Shift+Tab** also goes back in history. Terminals and Rovers have **Prev** and **Next** buttons for the mouse. For more keys, choose **Tools → Keys**. In the file editor, click **Save**.

With the regular terminal open, you can also type these pairs one character at a time at the shell prompt.

| Type | Action |
| --- | --- |
| `;;` after `cat dem` | Accept the highlighted completion |
| `!!` at an empty prompt | Recall the last command without running it |
| `!+` after recall | Go forward in history |

These shortcuts require an unquoted shell line. Pasting a pair, typing in the file editor or answering a program's `read()` leaves the punctuation intact. The arrow keys also work for commands containing quotes.

The focused text field reports navigation key presses and repeats. Glyph sends an immediate release for each of these presses because the field has no separate key release event. Programs that depend on how long you hold a key may behave differently. Desktop file drops are unavailable. Copy the contents into the editor with **Ctrl+V**.

## Open your recipe notebook

Type `/glyph recipes` in game chat. Every player can open it, even before building a computer. Start with **Logic Core**. The 42 **Workbench** cards show the ingredients for one batch and the number it makes. All use basic Tinkering. You can also check each recipe in a Rover with the preview command on its card.

The 42 **Cargo** cards show how to arrange parts for a refit, make bands, bind printed pages and craft maker heads. To fit a Radio on the left arm, for example, put the packed Rover in Cargo slot 1 and the Radio in slot 2. Leave the other slots empty and choose **Refit**.

Search by name, ingredient or item ID. Choose **Workbench** or **Cargo** to filter and choose it again to clear that filter. Click **All recipes** to see only discoveries. Click **Found only** to see everything again. The teal bars mark discoveries. Carry a Terminal to find the Radio card, or a Disk Dock to reveal all sixteen Disk colours. You can still craft an undiscovered recipe.

**Alerts on** switches discovery notices off. Your discoveries and alert preference stay with your character when you spend an item or restart the server. The notebook only displays items. It cannot take materials from your inventory.

## Leave a message

Make a **Copper Sign** at the Workbench under Tinkering with one Copper Bar and two Sticks. Use the placed sign, edit the four lines and choose **Write sign**. Each line fits 15 characters. If another player saved a change while you were typing, **Reload** brings in their message.

With a Copper Sign in a Rover's highlighted slot, run `assert(turtle.place("East gate\nClosed"))`. One or two lines start on the second row. Longer messages start on the first row. The Rover keeps the first four rows and the first 15 characters on each. Use `turtle.placeUp` or `turtle.placeDown` to write above or below.

## Drive a Rover

**Check tool changes in saved programs.** The Rover command `unequip right` or `unequip left` selects the first empty Cargo slot, starting at 1, even if the mount is already empty. If all slots hold items, a matching stack can still take a part when there is room. A full load with no room for that item leaves the part fitted.

Use `unequip right 10` to start at slot 10. Leave that slot empty to receive the part. Use `unequip right selected` for the earlier behavior that starts at the highlighted slot and leaves it selected. Direct Lua calls to `turtle.unequipRight()` and `turtle.unequipLeft()` still keep the selected slot. Both `equip 4 left` and `equip left 4` still fit a part from slot 4. Extra arguments now show usage and leave Cargo alone.

**Check saved dance commands.** Use `dance 16` for the previous sixteen turns. Try `dance 4` to watch the tracks turn in place and finish facing the same way. Numbered dances need no fuel.

For a longer routine, clear a five-by-five floor with one open block above the centre. Start in the middle and send `dance` without a number. It spins, jumps, backs around small squares and steps sideways. A full jump costs two moves. A square or a full sidestep costs four. A sidestep goes up to two blocks out and back. If the way out is blocked, it retraces only the steps it took. With no fuel the Rover keeps turning in place. A recording in a connected Disk Dock can play along. Open Keys and press Down to finish, or use Stop to interrupt. Check its facing and height before sending another command. A key during a jump can leave the Rover one block up.

To move a workshop Terminal, face it with a Quarry Rover and select an empty cargo slot. Call `turtle.dig("right")`, move or turn, then call `turtle.place()`. The Terminal keeps its serial number and saved files. Run `peripheral.wrap("front").turnOn()` to start it. When you pick up a Dock, the Disk takes a separate slot. Pickups start at the selected slot and wrap from 16 to 1. Excess items fall to the ground.

Open **Cargo** and put charcoal in slot 1. Choose **Terminal** and send `refuel 1`. One charcoal pays for 80 moves. In Lua, `turtle.refuel(1)` uses one item from the selected slot. Use `turtle.select(6)` to select the second slot in the second row.

Use `turtle.refuel(0)` to test the selected item. A full tank still accepts valid fuel and leaves it in Cargo. Read `turtle.getFuelLevel()` to check the amount stored.

A waiting program can call `os.pullEvent("turtle_inventory")` for the next Cargo change. Check the slots first in case the supplies are already there. Starting a Rover, looking in Cargo or selecting a slot leaves the program waiting. Several writes in one tick can share an event. The event has no slot number, so read the slots again when it arrives.

For a chest, `turtle.suck(5)` takes up to five items from the first stack that fits in Cargo. If every slot holds Dirt and the chest has Charcoal followed by Dirt, the Rover skips the Charcoal and tops up a Dirt stack starting at the selected slot. Use `turtle.suckUp` or `turtle.suckDown` for a chest above or below.

To pick up loose items, face them and call `turtle.suck()` for one stack that fits. Use `turtle.sweep(3)` to collect up to three items across several stacks. Both commands default to 64 items and start filling the selected slot. Try `sweepUp` or `sweepDown` for the spaces above and below. Facing storage, both commands use the same inventory transfer.

Send `go forward 2 right forward` in a clear area. The shorter `go fd 2 rt fd` takes the same route. Directions ignore case. Use `fd` or `forwards`, `bk`, `up`, `dn`, `lt` and `rt`. The one-letter shortcuts also work. Turns are free. Try `turn lt 2 rt` to finish facing left. A Rover moves with its program, fuel and cargo. The console follows the same Rover up to eight blocks from you. If it moves out of reach or you lose access, the page closes. Move closer and reopen it where it stopped.

If another Rover or a block obstructs the route, `go` waits and tries the same step again. Clear the way or use **Stop** to cancel. For the previous behavior, send `go --once forward` to give up on the first failed step. An empty tank, a claim or a world boundary ends travel. The Rover follows each direction in order, so a typo further along a route can leave the Rover partway through the trip.

For turns, tools and signals, imagine looking out through the Rover's eyes. Its right arm is on your left when you face it. If it starts facing south, `turtle.turnRight()` points it west. Its outputs turn with it. A Signal Relay also uses its own facing. For a Terminal, stand facing the screen to identify left and right.

Check overhead and to both sides before sending `tunnel 3` on a Quarry Rover. It clears a passage three blocks wide and two high. The starting block is the bottom centre of row one. After three rows the Rover stands two blocks ahead and has used eight fuel. The Rover tries to use the selected item in gaps under the centre of each row. Put building blocks in that slot and keep animals clear. If a creature blocks a step, the Rover may swing at it. The counter records successful digs and hits. It reports every 25 and at the end.

For the previous round trip, send `tunnel 3 return`. It clears the same three rows, leaves floor gaps alone and comes home for a total of ten moves. Use `tunnel 3 narrow` for a single lane starting one block ahead. That version uses three moves and leaves the Rover at the end. Load more fuel into Cargo if the Rover pauses.

Both `equip 2 left` and `equip left 2` fit an upgrade from slot 2. To craft, load the ingredients and check them with `craft 0 Glyph_Logic_Core`. Send `craft 2 Glyph_Logic_Core` for two batches or `craft all Glyph_Logic_Core` to keep going while materials and storage last.

For a regular Workbench recipe, select an empty slot to collect the result there. The Rover fills available slots in order, wrapping from 16 to 1. For example, with two Copper Bars and a Cyan Crystal in the first two slots, run `turtle.select(16)` then `turtle.craft(1, "Glyph_Logic_Core")` to put both cores in slot 16.

### Refit a computer or network fitting

Open a Rover's **Cargo**. Leave only the part and materials for one operation. Click **Refit**. The result stays in the original slot. An upgraded computer keeps its serial and files. From the shell, `craft 0 refit` checks first and `craft 1 refit` spends the parts.

| Goal | Place in Cargo |
| --- | --- |
| Change a wired connection | One Link Plate becomes a Link Port. Put in a Link Port by itself to get a Link Plate back. |
| Build a Runic Terminal | One plain server-issued Rune Relay, seven Gold Bars and one Cyan Crystal. This consumes the Relay and gives no additional command permissions. |
| Fit a Rover | Put the packed Rover between two parts in one row. It faces you, so your left is its right. Leave out a part to fill just one empty mount. |
| Fit a Pocket | Put a Radio, Rift Radio or Chime directly above the Pocket. Try slots 1 and 5. |
| Gild a regular Terminal or Pocket | Add seven Gold Bars. |
| Gild a Rover | Add fourteen Gold Bars. Both arms keep their existing equipment. |
| Give a Terminal tracks | Add one Small Crude Chest and seven Iron Bars. For a Gilded Terminal, use seven Gold Bars instead. Fit tools separately. |

Each mount takes one item. A used mount stays in place. Unload the machine and use `unequip` on it before installing a replacement.

The Rover reports the number of primary items it made. From Lua call `turtle.getLastCraftCount()` after `turtle.craft`. A recipe check or failed attempt returns a count of zero. The shell commands `refuel 1` and `refuel all` scan occupied slots in order from slot 1. The last slot checked stays selected. A lava canister counts as one item even if the empty canister goes back into the same slot. For the earlier behavior, use `refuel --selected 1` or `refuel --selected all`. This checks the selected slot first, wraps around once and restores the selection. Automatic refuelling during mining also preserves your selection.

The Quarry starts with a pickaxe on the right. The Orchard starts with a hoe, and the Gilded Rover carries a sword. Put a Radio in cargo slot 2 and send `equip left 2` to fit it alongside the tool. Send `unequip left` to return it to cargo. Leave room in the inventory for anything you take off. A Pocket Terminal uses `equip Glyph_Radio` and `unequip` for its back slot.

Gilded Rovers resist blasts. In the workshop test a blast broke the nearby Terminal and dropped it with the saved drive intact. The Gilded Rover kept its Radio, cargo and running program.

For a coloured Rover, choose **Cargo**, place one pigment in the highlighted slot and click **Dye Rover**. Try Azure Petals for light blue or Storm Petals for gray. Lattice paintballs cover all 16 colours. Use water or Lattice Solvent to restore the original finish. A repeated colour leaves the pigment in cargo. Run `python tools/art/glyph_enamel_preview.py` to generate a local interactive colour chart for all four models.

`turtle.dye()` uses the selected pigment. Read the colour with `turtle.getColour()` or `turtle.getColor()`. A natural finish returns nil. With another Rover straight ahead, use `turtle.place()` to paint that Rover. A successful inspection includes `block.rover.finish` and a dyed Rover also has `block.rover.colour`. To clean a packed Rover, select it while above a Kinetic Cauldron with at least 250 mB of water and call `turtle.placeDown()`. The Rover stays in cargo with its files.

### Mix colours and fit bands

Place a packed Rover or Pocket Terminal in another Rover's **Cargo** with one or more pigments. Leave the other slots empty. Choose **Refit** or run `turtle.craft(1, "refit")`. Each occupied pigment slot supplies one unit. Two Red Petal slots and one Blue Crystal slot make a warmer shade than one of each. The header swatch shows the exact shade. In the world the casing uses the closest of the 16 enamels. For slot 5, read `turtle.getItemDetail(5,true).pocket.rgb` on a Pocket or `turtle.getItemDetail(5,true).rover.rgb` on a Rover. The value is a 24-bit number. An unpainted chassis has no RGB value.

Use **Refit** again with just the packed machine and a Kinetic Soaked Sponge to clean it. Keep the sponge for next time. A single Lattice Solvent also works and is consumed.

To give a packed Rover bands, put a Stick in another slot and add one of each listed pigment. Use **Refit**. The order is up to you.

| Band | Pigments |
| --- | --- |
| Rainbow | Red, Orange, Yellow, Green, Blue and Purple |
| Trans pride | Azure, Pink and White |
| Remove bands | Leave the Stick in Cargo and remove all pigments |

Painting or washing a Rover leaves the bands in place. Look for `rover.bands` in the detail returned by `turtle.inspect()` or `turtle.getItemDetail(slot, true)`.

Wood and crude tools lose one durability on each successful stroke. The last stroke removes the worn tool. Fit other standard tools at full durability. These keep their edge. Add-ons can specify their own rules. Check `turtle.getEquippedRight()` or `turtle.getEquippedLeft()` to see the fitted item.

Radios, Rift Radios and Chimes stack to 64 each. Fitting one uses one item. A Rover can return a Chime to a stack of 63 even if all 16 cargo slots are occupied. Reopen your channels after refitting a Radio.

### Carry more on a Rover

Craft a **Field Case** in Workbench Tinkering with one Logic Core, two Copper Bars and three Light Leather. Each case adds a separate 27-slot inventory. Open it in hand or equip it on either Rover mount. It travels with its contents. A Rover can load ordinary items and refuses another case.

Place the case in cargo slot 1 and some dirt in slot 2. Send `equip left 1`, then run the following program to load the dirt, list the case and return its first stack to cargo.

```lua
local bag=assert(peripheral.wrap("left"))
assert(turtle.select(2))
print(bag.pullItems())
for slot,item in pairs(bag.list()) do print(slot,item.name,item.count) end
print(bag.pushItems(1))
```

To send five items from case slot 1 straight to a chest in front, use `bag.pushItems("front",1,5)`. Two cases can exchange items by name. From a case on the left, use `bag.pushItems("right",1,8,27)` to send up to eight items to the last slot on the right.

Select an empty canister and call `turtle.placeDown()` to scoop a liquid source directly below. Select the full canister and repeat to pour into an empty space. Buckets work with water. Use `placeUp()` for overhead and `place()` for the cell in front. Leave room in Cargo for the returning item. A full lava canister gives up to 1,000 moves with `turtle.refuel(1)` and returns an empty canister. A Rover can cross water and place a Copper Sign in it.

Use `turtle.dig("right")` with a right-hand hoe to till bare dirt or grass in front. Use `turtle.digDown()` above an empty cell with dirt below it. You can also operate items and blocks that another Infinite mod registers for machine use. Select the item and call `turtle.place()` while facing the target.

For a small quarry, place a chest behind the Rover. Clear the space in front and to the right of its starting point. Give it plenty of fuel, fit a pickaxe and send `excavate 2 1`. It clears a two-by-two layer underneath, returns and tries to unload non-fuel items behind it. The second number limits the depth. Try `refuel all` to use fuel from the cargo slots. Use a disposable work area while testing digging.

**Check existing quarry scripts.** The single number in `excavate 2` now sets the width of a pit that includes the surface. It also opens the block directly below the start. Check the entire square ahead and to the right. Move valuables and animals out of the way. A blocked Rover can swing at a creature. For the former below-only cut, send `excavate 2 below`. The two-number form such as `excavate 2 1` still starts below.

For a single-number pit, keep the route back to the surface clear. The Rover comes back to unload when Cargo fills or fuel runs low. It can keep one fuel stack while unloading. If the console says `Waiting for fuel`, add fuel to Cargo to resume the job. Give the chest room for everything, including unused fuel at the end. The final total counts delivered items including supplies.

Use `local ok, block = turtle.inspect()` before digging. If `ok` is true, check `block.name`, `block.group`, `block.tags` or `block.state.facing`. For cargo, `turtle.getItemDetail()` reads the selected stack's name and count. Pass `nil, true` for more information such as resource tags, fuel, stack limit and tool wear.

Filter detailed items by family. For example, `local item = turtle.getItemDetail(1, true)` reads Cargo slot 1. Check `if item and item.tags["Glyph=Disk"] then print(item.name) end` to find any of the 16 colours or an Archive Disk. A Disk Dock is a separate device. The other family names are `Terminal`, `Pocket`, `Display`, `Rover`, `Print`, `Radio` and `Link`. The Print family includes Folios and Journals. Link includes both fittings and Data Cable. A placed Display has the same family in `block.tags` from `turtle.inspect()`.

Look for `RoverTool=Any` on light plants or `RoverTool=Hoe`, `RoverTool=Shovel`, `RoverTool=Sword` and `RoverTool=Axe` on specific materials. A ripe pumpkin can have both hoe and shovel hints. `RoverAction=Place` marks the empty bottle and wooden boat. `RoverAction=Use` marks the Apiary, Cauldron and Compost Bin. These are hints. Check the return value of the action because permissions, growth, space and the actual tool still matter.

Use `inspectUp()` and `inspectDown()` to check the spaces above and below. A pure Water or Lava source has `block.state.level == 0`. A sign standing in Water keeps the name `Glyph_Copper_Sign` and has `block.state.waterlogged == true`. To read the liquid in either case, check `block.fluid`. The table contains the liquid name, the Hytale asset ID in `variant`, the original fluid level and whether it is a source.

```lua
local ok, block = turtle.inspect()
if ok and block.fluid then
  print(block.name)
  print(block.fluid.name, block.fluid.source)
end
```

A pure liquid leaves `turtle.detect()` false. With an empty slot selected, `turtle.compare()` matches clear space. For movement, check the second result of `turtle.up()` and `turtle.down()`. A height limit, protected area or blocked destination leaves the fuel in the tank.

You can detect and inspect a plant even if you can walk through it. Fit a sword on the left and use `turtle.dig("left")` to cut wool or clear a spiderweb. A web can leave no drop. Fit a hoe to cut cactus. A hoe or shovel can collect ripe pumpkins or cut carved pumpkins. Early harvest leaves a growing pumpkin in place.

Any fitted pickaxe, hoe, sword, axe or shovel can clear single blocks of leaves, grass, flowers, bamboo trunks and bamboo saplings. A Radio or Chime alone cannot cut them. Leave room in Cargo for drops. Claims still apply.

**Choose an arm before an encounter.** `turtle.attack("right")` swings the right tool at an NPC directly ahead. Use `turtle.attackUp()` or `turtle.attackDown()` for the block above or below. Omitting the side tries the left tool first. A sword has 9 base damage, a hatchet 6, and a pickaxe, hoe or shovel 3. A miss or a blocked attack costs no durability. A successful hit uses the same wear rule as digging.

For a first wheat bed, face the Orchard Rover toward an empty cell above bare dirt. Put two wheat seed packets in cargo slot 1 and leave slot 2 empty. Run these lines once.

```lua
turtle.select(2)
assert(turtle.place())  -- Till the soil with the fitted hoe
turtle.select(1)
assert(turtle.place())  -- Plant one seed
```

Once the wheat ripens, use `turtle.dig("right")` with the hoe on the right. An early harvest returns false. Keep some cargo slots free for the drops.

For wool, put the Rover immediately above a tamed adult sheep. Select Basic Shears in Cargo and call `turtle.placeDown()`. The shears stay in the selected slot. For milk, use an empty bucket over a tamed cow. Keep room for the harvest. The animal needs time to recover before a player or machine can gather again.

With Infinite Circuitry, face a Compost Bin. Each `turtle.place()` with Packed Wheat adds one layer. After seven layers wait for ripening, select an empty slot and call `turtle.place()` to collect fertilizer. A Rover above the bin can feed it one item per `turtle.dropDown()`.

With Infinite Kinetic, put an Apiary near flowers. Once it holds 250 mB of honey, face it with a Rover, select an empty potion bottle and call `turtle.place()`. If you have a stack of empty bottles, leave space for the Honey Bottle. To pour it into a Cauldron below, select the filled bottle and call `turtle.placeDown()`. A bucket transfers 1,000 mB of water, a tankard 250 mB.

To launch a Wooden Boat, park the Rover over open water. Select the boat in Cargo and call `turtle.placeDown()`. Give the hull room on either side. The Rover keeps the boat on dry ground or when a boat is already in the way.

Moves, turns, tool strokes and most other physical actions take 0.4 seconds each. A second action waits for the previous one to finish. Timers and radio reception continue.

## Check the radio link

Save [checkin.lua](examples/checkin.lua) under that name on both computers. Place a Radio beside each Terminal. For a Quarry Rover, fit a Radio in the free left slot. A Rift Radio works in either position.

1. Send `checkin` on the receiving Terminal. It shows its ID and listens for 90 seconds.
2. On the other computer, use the number shown at the desk. If the desk says #12, send `checkin 12`.
3. Look for `Online` at the desk and a receipt on the sender. A Rover reports occupied Cargo slots and fuel in place of `Online`. It stays put and keeps its Cargo.

Each run handles one report. Start the desk again for another. If there is no receipt after eight seconds, check the number, distance and power on both devices. Use the example on a quiet channel with no unrelated programs running. Anyone in range can send a report.

## Make connections

- Place a **Radio** next to each Terminal. No central router is needed. Basic range is 64 blocks. Above Y 96 the higher antenna increases the range of both ends, reaching 384 blocks at Y 319. A **Rift Radio** on either end reaches any distance and other loaded worlds on the server. Keep both computers powered and loaded.
- With two Radios on one Terminal, one can listen while the other transmits. A replacement starts with its channels closed. Reopen them after a swap. Use `radio.getRange()` to check an antenna. The wider range applies to both directions.
- To receive a direct message, run `local radio = assert(peripheral.find("modem")) radio.open(1761) print(os.pullEvent("modem_message"))` first. On the sender, run `peripheral.find("modem").transmit(1761, 13, "north gate")`. Each Radio can listen on 128 channels numbered 0 through 65535. Use `radio.close(1761)` to free one slot or `radio.closeAll()` to clear them all.
- To relay rednet traffic, put a third Terminal and Radio within range of both ends and send `repeat` on the middle one. Leave it running. Check the number of modems at startup. Each new message adds one to the running count, even when several ports forward it. Direct modem packets need a program of their own to relay them.
- With rednet open, call `rednet.host("beacons","weather")` to register a station. Allow two seconds for duplicate name checks. Use `rednet.lookup("beacons","weather",3)` on another computer to look up the ID, including through a repeater.
- To check whether this computer hosts that protocol, use `rednet.lookup("beacons","localhost")`. If you get "Hostname in use", choose a new name or run `rednet.unhost("beacons")` on the original host. For a quick check of direct links only, set the third argument of `rednet.lookup` to zero.
- When building a custom rednet packet, give each message a fresh numeric `nMessageID`. Computers discard duplicates even if they come from different senders. The repeater remembers an ID for thirty seconds. For a direct message, transmit on the receiver's ID modulo 65500 and put its full ID in `nRecipient`.
- Send `gps` for the computer's own coordinates. To set up wireless positioning, place three Radio stations in a triangle, then a fourth higher up. Send `gps host` on each. On the receiving Terminal, send `gps locate` to measure the location of its Radio. Keep the five stations in the same world. A parked Rover with a Radio can serve as a host. Stop hosting before moving it and start again at the new position. Pocket Terminals can locate but cannot host. Each host shows its side, position and number of requests answered. Use `gps.locate(3,true)` from Lua to print distances. If the receiver shows two possible positions after the timeout, move one host off the plane of the other three, restart that host and try again. Custom beacons should send exactly three coordinates with both the destination and reply channel set to `gps.CHANNEL_GPS` (65534) when answering `gps.locate()`.
- Connect Link Ports with Data Cable for a wired network. Use `peripherals` to list connected hardware. Link Ports and Link Plates have both `modem` and `peripheral_hub` types. Radio and Rift Radio have only `modem`. With the device in front, run `print(peripheral.hasType("front", "peripheral_hub"))` to check for a wired connection.
- For a flush connection, craft a **Link Plate** from a Logic Core and Fibre at the Workbench under Tinkering. Mount it on a Terminal or the device you want to share. Open it and choose **Fit cable** with a Data Cable in your inventory. Join that cable to the other end of the network. Four cyan lights pulse when a message leaves the plate.
- To add a plate to an existing cable, carry the plate, open the cable and choose **Fit plate** beside the support. Open the plate to take either part. Removing its support drops the plate and leaves the cable. A Quarry Rover mines the cable first, then the plate.
- A plate connects to one device through the mounting face. A Link Port can share all six. A single connection omits its own computer. A second port sharing that same computer on the same network can make it visible.
- Open a Link Port to see each device and its name on the network. The copper socket marks the front. Choose **Hide** beside a face to stop sharing that connection or **Share** to restore it. New ports share all six faces. Messages still travel along the cable. Check for other ports touching the same device if it remains visible.
- Watch the Radio indicators move in sequence as it sends a message. The contact inside a Link Port moves on send and when you change sharing. The floating crystal identifies the Rift Radio.
- Send `chat host orchard` on one computer. Send `chat join orchard Ada` on another. Use `/users` in the room to see who joined and `/logout` to leave. Send a line with Send, or open Keys, type and press Enter. Up recalls earlier messages. Try `/nick Red Maple` for a two-word nickname. A host shows the guest count. Stop on the host tells connected guests to disconnect. A lost connection can take longer to detect. Chat only closes the modem it opened.
- Use a Gilded Display for colour and touch. A Press takes Ink in slot 1 and Paper or a Print in slots 2 through 7. Take finished Prints from slots 8 through 13. Starting a page spends one Ink and one sheet. Put a Print back in to add writing to it. If the tray fills up, collect a Print and retry endPage() to finish the current page.
- Inspect a Print in the first Press output with `press.getItemDetail(8).printout` or a carried sheet with `turtle.getItemDetail(1, true).printout`. The `pages` field counts sheets and `bound` is true for a Journal.
- Check `peripheral.find("inventory")`, `"fluid_storage"`, `"energy_storage"` or `"kinetic"` beside compatible machines. Use `rs.setAnalogOutput("right", 8)` to drive a Signals circuit.
- To watch a distant input, put a Terminal on your left and a Signal Relay beside it. Face both toward you. The Terminal reads sides as you look at its screen. The relay reads them looking out toward you. The two touching faces are both called `"right"`.
- Put a Link Port on the free side of the relay, then a Data Cable, a second Link Port and a second Terminal. On that Terminal use `local relay = assert(peripheral.find("redstone_relay"))`. Read `relay.getAnalogInput("right")` and `relay.getBundledInput("right")` to check the first Terminal. Check both readings again after `os.pullEvent("redstone")` because any input can wake the program.
- A device next to the Terminal can also appear under a wired name. To choose the wired Press, use `peripheral.find("printer", function(name) return port.isPresentRemote(name) end)` with the Link Port in `port`. Each call to `peripheral.wrap` or `peripheral.find` gives you a separate Lua table. Changes to that table stay local. Both wrappers still operate the same machine.
- For a wired device that might be disconnected, use `local ok, value = pcall(port.callRemote, name, "getPaperLevel")`. A missing device gives `No peripheral: <name>`. A missing method gives `No such method <method>`.
- Lay Signals **Bundled Wire** on a solid surface from one Terminal's right face to another's left face. Run `rs.setBundledOutput("right", colors.combine(colors.white, colors.black))` on the first. The other reads 32769 with `rs.getBundledInput("left")`. All connected senders share these sixteen colour channels. Sending 0 clears your own output.

Closing a Pocket Terminal keeps programs running while you carry it in the hotbar or normal inventory. Open another Pocket to use both at once. The first one can still receive radio messages and save files. Removing it from your inventory stops that session. Returning a powered Pocket to the same player restarts its startup program. Switch it off first to prevent this. A new holder opens it manually.

Insert a regular Terminal, Pocket or Rover in a Disk Dock to edit its files using a second computer. Check `disk.getMountPath("left")`, replacing left with the Dock side. Back up the old program before saving to `disk/startup.lua`. A docked computer keeps its own storage capacity. Only a writable Disk has a Disk ID. Take the computer out and open it to run the new program. Server-issued hardware cannot be mounted.

**Coloured Disks** use one Copper Bar at Workbench → Tinkering. Add a Blue Crystal for the original blue Disk. For the other colours, use one matching petal where available. Azure makes light blue and Storm makes gray. For magenta combine Pink and Purple Crystals, for lime use Yellow and Green, for light gray use White and Void, and for brown use Red and Green.

To change a writable Disk's colour, insert it in a Disk Dock. Put petals, a crystal or a Lattice paintball in hotbar slot 1. Check the colour offered and choose **Dye Disk**. Lattice Solvent restores blue. Each change costs one pigment. A Rover can also carry just the Disk and a stack of pigment, then run `turtle.craft(1)`. Use `turtle.getItemDetail(1, true).disk.colour` when the Disk is in slot 1. The serial number, label and 125,000-byte capacity stay with the files.

For a fresh Disk in Rover Cargo, put in one Copper Bar and one sheet of Glyph Paper. Add pigments in separate slots for a mixed colour or leave them out for blue. Use `turtle.craft(0)` to preview and `turtle.craft(1)` to make one. You can also mix pigments with an existing writable Disk or return it to blue with a Kinetic Soaked Sponge. The Dock shows a swatch. Read the exact colour of the Disk in slot 1 with `turtle.getItemDetail(1, true).disk.rgb`.

A red Dock light means the inserted item is unreadable. Check `disk.hasData("left")` before opening a file. An empty or red Dock returns false for `disk.getAudioTitle("left")` and no values for `disk.getLabel("left")`. A readable Disk without a recording or a label returns one nil for each call. The Press shows paper at the top and finished Prints at the front. With Signals, a comparator can read how full a Dock, Press or Rover is. Empty reads 0 and a full Dock reads 15.

To save a blank name, use `os.setComputerLabel("")` or `disk.setLabel("left", "")`. Pass nil or omit the name to remove it. A blank name is an empty string in Lua. Only strings and nil are accepted. Passing another type leaves the old label intact. The Archive Disk has a fixed label.

For physical automation, feed the Press Paper or a Print from above, add Ink from a side and collect finished Prints from below. A Rover above the Press can call `turtle.dropDown()` with Paper selected. A Rover below it can call `turtle.suckUp()` to collect a Print. A computer using the inventory API can address all 13 slots.

On a powered Lattice Inscriber in Sided mode, share the top and bottom tool trays of the upright machine with separate Link Ports on one cable. With the bundled API, Glyph can move one Logic Press between those trays. Wrap the loaded tray as `src` and set `target` to the empty tray’s network name. Use `src.pushItems(target, 1, 1)` and `src.pullItems(target, 1, 1, 1)` to move it and bring it back. Two views of the same slot still move zero. Earlier API builds identify only the backing block, so transfers between these trays may return zero.

Both halves of a large Crude Chest provide access to all 36 slots. A small one has 18. Wrap the chest above with `local chest = peripheral.wrap("top")`. To send up to 32 items from slot 1 to the last slot of a large chest below, use `chest.pushItems("bottom", 1, 32, 36)`. Omit the last argument to allow any available slot. Slots start at 1. A limit of zero or less moves nothing.

To sort one chest, place it on the left. Fill slot 1 with Dirt, put Charcoal in slot 2 and leave slot 3 empty. With `local chest = peripheral.wrap("left")`, call `chest.pushItems("left", 1, 7)` to move seven Dirt to slot 3. Without a destination, a move skips its source and tries other slots in order. It can fill more than one compatible stack. Use `chest.pullItems("left", 3, 7, 1)` to send the seven back. A move to the same slot or into an inventory with no suitable space returns zero.

### Sorting items from Lua

Use `pairs(chest.list())` on a wrapped inventory. Empty slots have no entry. Each key is the slot number, starting at 1. Compare the item name and optional `nbt` value to tell variants apart. Treat that value as an opaque identifier.

Use `chest.getItemDetail(slot)` or `turtle.getItemDetail(slot,true)` to see the displayed name, item groups, optional description lines in `lore` and potion effects in `potionEffects`. Effect durations are seconds. Standard names use the server's default language. A renamed item uses the name shown on the item.

For an empty slot, `table.pack(chest.getItemDetail(slot)).n` is 1. The single result is nil. This also applies to an empty Rover slot with `turtle.getItemDetail()` and a vacant side with `turtle.getEquippedLeft()` or `turtle.getEquippedRight()`. Calling `getLabel()` on an unlabelled computer gives one nil. On that computer, `os.getComputerLabel()` returns no values.

### Move liquids from Lua

Place an empty Kinetic Basin to the left of a Terminal and a Kinetic Fluid Tank holding at least 1,250 mB of Water to the right. From a saved program, run

```lua
local water = assert(peripheral.wrap("right"))
local basin = assert(peripheral.wrap("left"))
print(water.pushFluid("left", 1250, "Water"))
for slot, tank in pairs(basin.tanks()) do
    print(slot, tank.name, tank.amount, tank.capacity)
end
```

The Basin fills two inputs with 1,000 and 250 mB. Empty slots have no entry. Use `pairs` to see later slots when the first is empty. The face determines the order. On a Circuitry Refinery, enable shared pipes to reach both the inlet and outlet from one connection.

To bring the water back, run `water.pullFluid("left", nil, "Water")` in the same program. A positive limit caps the whole transfer. Omit the fluid name to move one available liquid. The return value counts mB moved. A full or incompatible receiver takes zero. For a wired machine replace the side with its network name. Use `pcall` to catch a broken connection, invalid target, unknown liquid or invalid limit.

On a Lattice Interface, a powered Drive can hold several liquids even when `tanks()` shows one output. With the Interface on the left and an empty Basin on the right, `peripheral.wrap("left").pushFluid("right", 125, "Water")` can draw water while lava is listed first. Each call moves just one liquid. Check `tanks()` again after emptying the first type to see what is available next.

### Optional peripherals from other plugins

Stowage adds [read-only stock pages and a low-stock display](../stowage/GLYPH.md)
to compatible inventories. An existing Link Port keeps its inventory address.
Server authors can [attach an inventory catalogue](../../docs/standard.md#inventory-catalogues-for-glyph)
without replacing the ordinary slot methods.

Run `peripherals` to see the sides and network names available to the computer. An add-on can give one block a group of named devices. Use `peripheral.find(type)` to get all matches as separate values. Assigning the result to one variable takes the first match. Use `peripheral.wrap(name)` to choose a specific device. A script can listen for `peripheral` and `peripheral_detach` when access changes.

A saved method follows its side or network name. While that name is absent, the method returns one `nil`. When the original device reconnects, the same method works again. If a different device takes its place, calling a method it lacks raises `No such method`. Check the current type with the name, for example `peripheral.hasType("left", "modem")`. A wrapper still reports the types it had when you made it.

Plugin authors can register a block face with `com.hytaleinfinite.glyph.Peripherals.register`. Return a `Device` with a distinct type and a method map, a `Device.hub` with named children, or `null` to skip a block. Each method receives the caller's computer ID and an ordered JSON array of arguments. Return a JSON array of results. Use a JSON null for a Lua nil and an empty array for no results. A lookup runs repeatedly on the world thread. Keep it quick and read-only. Close the registration when the plugin stops. Glyph checks block access on each call.

`com.hytaleinfinite.glyph.LuaApis.register(global, module, methods)` lets a server plugin provide a library to every computer. Pass a name such as `"workshop"` for a global, a path such as `"workshop.scales"` for a module, or both. Use `null` for an unused name. Register before boot. Each program can use `local scales = require("workshop.scales")` when that plugin is installed. The methods use the same arguments and return values as a peripheral. `LuaApis.sequenceLength(value)` counts the consecutive entries before the first nil in a JSON array. Expose only operations safe for every program. Close the registration to disable saved functions immediately. Reboot to see a new or replaced library.

`com.hytaleinfinite.glyph.Details.registerItems(field, provider)` adds a named table to detailed item inspections. `Details.registerBlocks(field, provider)` covers Rover inspections and Runic block queries. `Details.registerEntities(field, provider)` receives the owning world and a live entity reference on that world's thread after the claim check. Never retain that reference. For an item the callback receives its stack. For a block it receives the world, coordinates and block type. Return a small public `JsonObject` or `null` for unrelated assets. Core fields are reserved. Keep probes read-only and close your registrations when unloading.

For errors that a player can fix, a peripheral method may throw an `IllegalArgumentException` with a short message suitable for the Terminal. Other runtime failures return `Peripheral call failed` to Lua. The server log records the cause. A failed lookup or detail provider is removed until registered again.

Wrap a result factory in `Peripherals.references(factory)` to return Lua functions from a device. For example, if the device registers `read`, a returned JSON array `["read", {"sample":"read"}, null]` gives Lua a function, a table with a `sample` method and a trailing nil. Both calls check the block and the caller's access again. An ordinary method returning that array still sends plain data.

## Screens and programs

Send `about` to read the supported scripting interface and host on the first line, followed by the installed Infinite Glyph release and Lua version. In Lua, `os.glyphVersion()` reads the mod version, `_HOST` identifies Infinite Glyph and `os.version()` returns the compatibility identifier used by existing programs.

At the shell prompt, open **Keys** and type a few letters. Use the arrows to select a suggestion and **Tab** to accept it. Try `help mod`, `rs pu` or `monitor left help mod` with a Display on the left. Send `alias` to list shortcuts. `dir` and `ls` list files, `clr` clears the screen and `sh` opens a shell.

The shell checks the current directory first by default. If a local program has the same name as a built-in tool, use the full path such as `/rom/programs/list.lua` to start the built-in. A script can name an interpreter on its first line. For example, a file starting with `#!reader` starts your `reader.lua` with the absolute path of the file followed by the arguments you supplied.

Send `edit check.lua` at the prompt to load the editor beside the screen. For an editor inside the screen, send `edit --screen check.lua` or `monitor right edit check.lua` on a connected Display. Use **Keys** to type. When a suggestion appears at the end of a line, **Up** and **Down** cycle through the choices. **Tab** or **Right** accepts one. Try `pri`, then **Down** and **Tab** for `printError(`. With no suggestion, **Tab** adds four spaces. **Backspace** removes a four-space indent in one step. Scrolling leaves the insertion point where it was until you click. **F2** saves and **F5** runs the current draft. Press a key to return. Open the menu with **Ctrl** and use arrows and Enter, or click **Save**, **Run**, **Undo**, **Redo**, **Print** or **Exit**. Printing takes paper and ink from a connected Press. Choose Exit twice to discard unsaved changes.

Try `shell` to test shortcuts in a second prompt. Use `cd rom` and `alias here list`, then `exit` to restore your previous folder and shortcuts. When writing your own menu with `cc.internal.menu`, use `handle_event` for the selected entry or `handle_index` for its position. Both return `false` when you dismiss the menu with Ctrl or Escape.

When a program stops on a typo, look for the source line and the carets below it. For example, `prnit(x)` can suggest `print`. The command prompt also suggests close matches.

Send `clear palette` to restore all 16 colours while keeping the text and cursor in place. `clear` or `clear screen` erases the text and moves the cursor home. `clear all` does both.

Use `label set "North Mill"` to name the computer. For a Disk on the right, check `peripherals` for `right (drive, inventory)`, then send `label set right "Map Box"`. Quote names with spaces and check the confirmation. An unknown Dock or empty slot leaves the names alone. `id right` shows the recording title first on an audio Disk. Use `disk.getID("right")` in Lua for its serial number.

Send `type notes` to check whether notes is a file or folder. Use `cat notes` to read it. Use `id right` to identify a Disk in a Dock on the right. Get its current folder with `disk.getMountPath("right")` in Lua. Ejecting a different Disk leaves this folder in place. Check the name again after rebooting.

To back up a group of files, make a directory with `mkdir disk/backup` and send `cp *.lua disk/backup`. Use `mv` to move matching files instead. Both commands keep existing destination files. Check the paths carefully before using `rm` with a wildcard.

Send `redstone probe` for active inputs and incoming wire colours. Use `redstone probe all` for all six levels and masks or `redstone probe top` for a single side. Try `redstone set right 12` for an analogue output and `redstone set left blue true` for a bundled wire.

**Check timing in older programs.** In `redstone pulse front 2 0.5`, the final number is a complete period. Both pulses spend 0.25 seconds at 15 and 0.25 seconds at 0. The command waits through the final low half. With a named colour, `redstone pulse right blue 2 0.1` keeps the existing Glyph timing of 0.1 seconds on each time and a 0.1 second gap. Stop switches off the pulsing output. The other colours and the analogue level stay unchanged during a colour pulse.

Place matching Displays facing the same way in a rectangle. The default limit is eight wide and six high. At scale 1, one panel shows 7 columns by 5 rows. Two side by side show 18 by 5, and three show 29 by 5. A single panel at scale 0.5 shows 15 by 10. A change in size clears the screen. Listen for `monitor_resize`, check `panel.getSize()` and redraw. On a Gilded wall, `monitor_touch` starts at 1, 1 on the top left panel. Nearby players see live text on the blocks. The physical screen uses the closest ink for custom colours.

For a denser dashboard use `panel.setFineGrid(true)` at scale 1 to get 29 columns by 12 rows per panel. At 0.5 this doubles to 58 by 24. Check the current setting with `panel.getFineGrid()`. Use `panel.setFineGrid(false)` to return to the standard grid.

Two Terminals can write to the same Display. They share the cursor, colours and palette. Give each program a row and set the cursor before every update. Pad shorter text with spaces to erase the old ending. `clear()` and `scroll()` affect the whole wall.

Use `shell.execute("say", "two words")` for a single text argument with spaces. Convert numbers to text with `tostring` before calling `shell.execute`. In a command line, each double-quoted phrase is its own argument, even next to a word. A second shell parses its command line again. For a reader that needs the original arguments, put `#!reader` on the first line of the script. The reader receives its own name in `arg[0]`, the absolute script path and then the arguments. `shell.getRunningProgram()` identifies the script. A chain of up to 99 directives can lead to a reader. If a chain repeats, the error names the file where the 100th directive would occur.

Tab adds a trailing space after a command that offers argument suggestions. `shell.completeProgram` returns only name endings. In a Lua loop use `shell.complete(line) or {}` to handle a missing suggestion list. New files, renames and Disk ejections appear on the next completion. `fs.complete("", "jobs")` starts with `.` and `..` in an existing jobs folder. Use Boolean values for `include_files`, `include_dirs` and `include_hidden`.

Gilded computers show the active script’s name on its tab and restore the previous title on return. `shell.switchTab(n)` returns no value. For a success flag use `multishell.setFocus(n)`.

Gilded computers have **New tab** and **Next tab** controls. Try `bg gps host` to run a beacon while using the shell. Send `tabs` to see the titles, `tab 2` to switch or `exit` to leave a shell. Typing and **Stop** apply to the selected tab. Background tabs still receive timers and peripheral events.

When a program calls `read()`, use **Keys** to edit the answer. Use Up and Down to cycle through suggestions, then Tab or Right to accept one. When there are no suggestions, Up and Down recall any history the program supplies. Click or drag with the left button to move the insertion point in a long answer.

Separate computers take turns during a long calculation. Tabs on one computer share its time. A loop doing only computation for about seven seconds raises "Too long without yielding". Split the work into smaller batches and call `sleep(0)` between them, or use `os.pullEvent()` to wait for input.

Choose **Keys** to type into an interactive program or send individual keys. Click the output area with either mouse button. For a drag, choose **Drag**, click the starting cell, click more cells and choose **Release**. To import the editor contents as a new file, enter a filename, send `import`, then choose **Transfer**. It saves the filename in the current shell directory.

On a Gilded Terminal, send `paint crest.nfp`. Pick a colour at the right with either button, then draw with the same button. The right brush starts as an eraser. Use the bottom row to save, undo or quit. With **Keys** open, **Ctrl** highlights Save. Use the arrows to change the selection and **Enter** to choose it. **Escape** closes the menu. If you quit with unsaved changes, the default choice is **Back**. A failed save on a full Disk keeps the previous picture intact. Stay in Paint and make room before retrying. Reuse the result in a Lua program with `paintutils.drawImage(assert(paintutils.loadImage("crest.nfp")), 1, 1)`. To draw on a Gilded Display attached on the right, try `monitor right paint crest.nfp`. Display touches act like left clicks.

Send `help index` for the handbook, `help index r` for topics beginning with r, or `help modems` to try a wireless connection. For a long entry, choose **Keys**. Up, Down and the wheel move one line. PgUp and PgDn keep a line in common. Home and End move to the top and bottom. Try `help whatsnew` to jump between headings with Left and Right. Those keys turn pages in plain text. Clicking the left or right half always turns a page. Q and Esc close the reader.

Use `help.setPath("/guide:/rom/help")` to look in your own folder first. A local `intro.txt` in that folder changes the page opened by `help` in the same session. A `.md` page can use headings starting with a hash and a space, bullets starting with an asterisk and a space, and inline code between backticks. A `.txt` page shows those characters as typed.

Send `list rom` to explore the read-only system files. Copy a file to writable storage before you edit it. Lua's `require` looks beside your program first. For example, `local lines = require("cc.strings").wrap("Workshop online", 10)` loads the built-in text module.

To prepare a project, send `mkdir jobs/north jobs/south "old logs"`. Choose **Transfer** at a shell prompt to put a new file in the current folder. The shell keeps the command you were typing and its cursor position. Existing files are protected. To replace a file deliberately, choose **Save** in the editor.

Send `monitor scale right 0.5` for smaller letters on the Display to your right. The scale goes up in half steps to 5. Changing it clears that screen. Try `monitor right hello Ada` to see the new size.

A command like `monitor right touch.lua` starts on the Terminal and sends the program’s output to the Display. A missing program is reported on the Terminal. On a Gilded Display, a program listening for all events sees `monitor_touch` and a left `mouse_click` for the same tap. Handle one of them per action. The click starts a 0.1 second timer. Each `mouse_up` uses that tap’s own position. A wall change can deliver `monitor_resize` and `term_resize` before the release. The Display guide’s tap example uses `parallel.waitForAll` to wait for both in either order. If a tile is removed, listen for `peripheral_detach` on the selected side and save your work. Wait for `peripheral` on that side and check the new size before drawing again.

For workshop notices save one message per line in `news.txt`, then send `set motd.path /news.txt` and `motd`. To restore the built-in messages send `set motd.path nil`.

Send `lua` for an interactive prompt. Send `x = 6` on one line and `x * 7` on the next to see 42. Leave with `exit()`. A bare `exit` shows the reminder. In **Keys**, use Up for recent lines and Tab for completion. Blank lines and consecutive duplicates stay out of the prompt history. The shell retains its own history during a session.

To track down an error, start a fresh Lua prompt. Enter `function price() return cost + 5 end` and then `price()`. The error points back to `lua[1]:1`, the first line of the first compiled input. Enter `cost = 18` and call `price()` again. It returns 23. A spelling suggestion for `prcie()` can also use the names you define here. At the shell, type a saved program’s name directly. Glyph also accepts a single statement such as `lua print('gate', 61)`.

At boot, a file named `startup` takes priority over `startup.lua`. Files directly inside the `startup/` folder run next in name order, including names beginning with a dot. Subfolders are skipped.

**Use only trusted Disks.** Terminals, Rovers and Pockets check attached Docks for startup programs by default. Runic Terminals start with Disk boot off. The first Disk in peripheral order with a startup file or folder replaces local startup for that boot. The scan visits bottom, top, back, front, right and left. Remote names follow their hub. With Docks on both sides, the right one can boot first even when its folder is `disk2`. Run `print(disk.getMountPath("right"))` to check. Even an empty `startup/` folder selects that Disk. Before connecting a shared Dock, send `set shell.allow_disk_startup false`. To disable local startup too, send `set shell.allow_startup false`.

## Games

Try `worm` for Lantern Garden or use a Pocket Terminal to play `falling` for Glassfall. Choose **Keys** for the arrows. On a Gilded machine send `redirection 1` to start the first of thirteen Beacon Run puzzles. Send `adventure` to explore Dawn Relay with text commands. Type `help` inside the adventure for available actions.

Send `worm classic` to choose a fixed speed from 1 to 3. Use Up and Down, then Enter. In Glassfall, `falling classic` offers nine starting speeds. Use the number keys or Left and Right, then Enter. In this layout, Down or S drops a piece and Space pauses or resumes. Enter after a loss returns to the speed picker. The short commands keep the original controls. Both games accept W A S D.

In Beacon Run, F cycles through Normal, Fast and Slow. P pauses a moving spark. Use the controls above the board for the same actions with a pointer, or the X in the upper right to leave.

A **Resize** prompt gives the columns and rows needed to continue. The board waits for more space. **Q** still quits. Lantern Garden needs the original area, Glassfall needs 26 columns and its original height, and Beacon Run needs 24 by 12. Quitting after a retry saves the highest score you reached. In Dawn Relay, `load` leaves your trip in place if the checkpoint is unreadable. Wait for `Saved.` before quitting.

## Runic machines

Ask a server operator for a **Rune Relay** or **Runic Terminal**. To turn a plain Relay into a Terminal, put it in Rover Cargo with seven Gold Bars and one Cyan Crystal, then choose **Refit**. The Terminal provides a colour screen and a Lua `commands` API. The Relay stores one command that a connected computer can run. Both understand `getpos`, `dimension`, `getblock` and `testforblock`. Block queries require loaded locations that the machine may access. One `commands.getBlockInfos` call can read up to 4,096 blocks.

Operators can set `-Dinfinite.glyph.commandRequireCreative=true` to require both Creative mode and the `infinite.glyph.commands` permission for local or remote Runic Terminal use. The default is false. The permission is required even when Creative mode is optional. Set `-Dinfinite.glyph.commandBlockEnabled=false` to hide Rune Relays from the Lua peripheral API, including through Link Ports. Other devices and the Runic Terminal's own commands remain available.

Use `commands.getDimension()` on a Runic Terminal to find its world name. To inspect that world from another Runic Terminal, supply the name as the last argument to `commands.getBlockInfo` or `commands.getBlockInfos`. For example, `local ok, block = pcall(commands.getBlockInfo, 104, 82, 103, "farshore")` reads the block at those coordinates if access is allowed. On failure, `block` holds the reason. This works without a Radio and leaves the Terminal in its original world.

Supply opposite corners in either order to read an area. Both endpoints count. The first result is the lowest X, Y and Z. X advances first along the row, then Z, then Y. An unavailable cell stops the entire request.

To find the two nearest accessible chickens within ten blocks, use `local flock = commands.getEntities("@e[type=hytale:chicken,distance=..10,sort=nearest,limit=2]")`. Walk the list with `ipairs`. Each result has a type such as `hytale:chicken` in `name`, a readable `displayName`, a map of `tags` to `true` and a `dimension` giving its world. Living targets with health stats also have `health` and `maxHealth`. For older programs, `role` holds the original NPC role or username. `id` is still the category and `Pos` lists X, Y and Z.

Use `@a` for all players, `@p` for the nearest player, `@r` for a random player, `@s` for the player who started this session in this world, `@e` for entities and `@n` for the nearest entity. A player name or UUID also works. Searches can reach loaded worlds. Specifying a distance, origin or box confines the search to this world. Distance starts at the block centre unless overridden. Only accessible players, NPCs, loose items, projectiles, boats and minecarts can appear. Nothing loads new terrain.

Filters include `name` for the displayed name, `type` for a type or #group, `tag`, `gamemode` (creative or adventure), `x_rotation`, `y_rotation`, `distance`, `x,y,z`, `dx,dy,dz`, `sort` (nearest, furthest, random or arbitrary) and a positive `limit`. Prefix a name, tag, type or mode with `!` to exclude it. For a range, use `2..5`, `2..` or `..5`. Use `pcall` to handle invalid selectors and results too large to return.

Place the Relay one block east of a Runic Terminal, at the same height. On the Terminal send `exec testforblock ~1 ~ ~ Glyph_Rune_Relay`. Then run this program. Each command measures offsets from the block running it.

```lua
local relay = assert(peripheral.find("command"))
relay.setCommand("testforblock ~-1 ~ ~ Glyph_Runic_Terminal")
print(relay.runCommand())
```

A Runic Terminal requires local approval from a player with the `infinite.glyph.commands` permission. Once approved, it can run server commands while that player is offline. The placed computer retains approval through reboots and world loads. Breaking it or moving it removes approval. Commands run as a non-player sender and check the approver's current permissions. Some commands need a player.

By default an approved Runic Terminal can use registered commands within those permissions. Restrict the permitted names with a comma-separated list such as `-Dinfinite.glyph.commands=kinetic`. Set `-Dinfinite.glyph.commands=` explicitly to disable native commands. A Rune Relay attached to an ordinary computer requires an explicit list and a permitted operator online in the same world.

For a read-only example with Infinite Kinetic, a test server can allow `-Dinfinite.glyph.commands=kinetic`. This enables the whole command family subject to player permissions. A player who also has `kinetic.inspect` can start the Runic Terminal and run `local ok, lines = commands.kinetic.settings("RailSpeed") print(ok, table.concat(lines, " "))`. Use `commands.list("kinetic")` to see which subcommands are available.

## Pages and sound

Choose one of 16 swatches beside the Ink slot. **Next page** shows the colour the Press will use for the next sheet. An open page keeps its current colour. Use `p.setInkColour(colors.blue)` or `p.setInkColor(colors.blue)` before `p.newPage()` for the same effect from Lua.

```lua
local p = assert(peripheral.find("printer"))
p.setInkColour(colors.red)
assert(p.newPage())
p.setPageTitle("Orchard")
p.write("North gate")
assert(p.endPage())
```

To add a blue line, put that Print in the first Paper slot and supply one more Ink. Run the following program.

```lua
local p = assert(peripheral.find("printer"))
p.setInkColour(colors.blue)
assert(p.newPage())
p.setCursorPos(1, 2)
p.write("Opens at dawn")
assert(p.endPage())
```

Hold a Print from the Press and use it to read the page. Put another Print or Folio in the next hotbar slot, wrapping from the last to the first. **Add pages** consumes one Fibre from the hotbar and appends those pages in order. A Folio holds up to 16 pages. **Bind journal** seals just the pages you hold for one Fibre and one Leather from your hotbar. You can still turn the pages afterward.

For automatic binding, arrange the materials in any 3 by 3 area of Rover cargo and leave the other slots empty. One Fibre joins at least two stacks of Prints, Folios or Paper into a Folio. Include at least one printed stack. Paper adds a blank page. Include one Leather to make a Journal, which can also start from a single Print or Folio. The Rover reads slots in order, uses one item from each occupied slot and returns the result in the first printed slot. The limit is 16 pages. Use `craft 0 Glyph_Folio` to check and `craft 1 Glyph_Folio` to bind. For a leather cover, use `craft 1 Glyph_Journal`.

Craft a **Print Frame** with one Copper Bar, one Fibre and four Sticks in Workbench Tinkering. Place it on a wall and use it to insert a Print, Folio or Journal. Choose **Next** or **Previous** to change the page for everyone. Its brass clips lift as the page changes. A Rover facing the frame can insert a book with `turtle.drop(1)` or collect it with `turtle.suck(1)`.

### Read and run programs on a Script Stand

At Workbench → Tinkering combine one Print Frame, two Iron Bars, one Copper Bar and one Cyan Crystal. Put the **Script Stand** on top of a chest. Use the stand and put a Pocket Terminal in the slot. Choose **Open Pocket**. The Pocket keeps its back upgrade and can use the device underneath as `bottom`. To count the slots in the chest, run

```lua
local chest = assert(peripheral.wrap("bottom"))
print(chest.size())
```

Close the console and use the stand again to take out the Pocket. Take it off the stand to change its back upgrade. Save your program before moving the Pocket. A powered Pocket starts its saved `startup.lua` from the beginning on remount.

You can also put a Print, Folio or Journal in the slot. Use **Next** and **Previous** to turn the page for everyone. The brass clips lift and the stand sends a short signal when the page changes. With Signals, a comparator reads 0 for an empty stand, 15 for a Pocket or single sheet and 1 to 15 from the first to the last page of a book. A three-page Journal gives 1, 8 and 15.

With a Chime attached, send `speaker play pulse.dfpwm` to play your own DFPWM data from the virtual drive. For a WAV file, use one channel at 48 kHz with unsigned 8-bit PCM or DFPWM. Send `speaker play signal.wav right` to use the Chime on the right. Send `speaker stop right` to clear one queue. Use `speaker stop` to clear every connected Chime.

If web access is enabled, you can replace the file path with a direct HTTP or HTTPS URL for your own recording. The server’s existing URL and size limits apply. Glyph reads the response into memory without saving a file. The command rejects Ogg, FLAC, ID3-tagged MP3 and HTML headers before any samples reach the Chime. Use `speaker sound SFX_Metal_Hit 0.4 1 right` for a sound effect. Volume runs from 0 to 3 and the command accepts pitch from 0 to 2. The game plays pitches below 0.5 at 0.5.

Use `dj play left` for the first nonempty raw DFPWM file on the left Disk. Without a name, `dj play` chooses at random from the Docks with audio. Use `dj stop` to stop queueing audio. A sample already sent to the client may finish playing.

Use `peripheral.find("speaker").playNote("bell", 0.4, 12)` to ring a bell. Volume runs from 0 to 3 and pitch runs from 0 to 24, including fractional steps. By default each Chime can queue eight notes and one effect per tick. Notes can play during a sample stream. Effects wait for you to retry after the stream ends. Try `speaker sound SFX_Glyph_Note_Pling` or `speaker sound block.note_block.harp`. Some names have no matching sound in this pack and stay silent even if the request succeeds.

## Display and Chime settings for server owners

The server uses `-Dinfinite.glyph.displayWidth=8` and `-Dinfinite.glyph.displayHeight=6` by default. Each dimension can range from 1 to 32 blocks. Larger rectangles split into separate walls when they exceed either limit. Resizing a wall clears its text, so save your drawing program before changing these values. At scale 0.5 a 32 by 32 wall has 676 columns and 451 rows, or 1,856 columns and 768 rows on the fine grid. The server tests cover all 1,024 panels. Client performance on a wall that large is unverified.

To set server defaults, use a JVM option such as `-Dinfinite.glyph.defaultComputerSettings=list.show_hidden=true,motd.enable=false`. Every boot applies comma-separated choices first, then the computer's saved `.settings` file. Values may be numbers, `true`, `false`, `nil` or plain text. Programs can read the configured string as `_CC_DEFAULT_SETTINGS`. Keep private information out of it. Invalid entries are skipped.

When upgrading a shared workshop from an earlier playtest, set `-Dinfinite.glyph.defaultComputerSettings=shell.allow_disk_startup=false` before the first boot to keep the previous local-only default. Computers with an explicit saved choice retain it. Review local `startup/` folders for dot-prefixed files, which now run at boot.

Use double quotes for a phrase such as `set test.sign "North Mill"`. The command reads one value and ignores any extra words. It recognises Booleans, numbers and `nil`. For a table or the text `"true"`, use Lua's `settings.set` and call `settings.save()` to keep the change. When you clear an override, the `setting_changed` event gives the key, `nil` and the previous value. Call `settings.get(key)` for the restored default. With a table override, edit the copy from `settings.get` and set it again to notify other programs. The override in `settings.getDetails(key).value` is live.

Send `set list.show_hidden true` to show files beginning with a dot. New files get the suffix in `edit.default_extension` or `paint.default_extension`, normally `lua` and `nfp`. Existing files and paths containing a dot keep their names. Set the suffix to an empty string in Lua to disable it. The Lua prompt supports `lua.function_args` and `lua.function_source`. Enable `bios.strict_globals` to catch accidental global assignments in a new program. Use `local` or deliberately write to `_G`.

On colour computers `set bios.use_multishell false` followed by a reboot hides tabs. Set it to true and reboot to restore them. `motd.enable` controls the welcome message at boot. It defaults to on except on a Pocket. Set `motd.path` to choose the message files, separated by colons. Blank lines count as messages. If none of the files supply any lines, the message reads `missingno`.

If a program hasn't called `getFiles()` five seconds after you use Transfer, the editor shows an unread notice. Check the destination before retrying. At the prompt send `import` and transfer again. To leave a waiting import, open Keys and press Q. To decline a replacement after sending files, answer `no`. The server can set `-Dinfinite.glyph.uploadNagDelay=5` from 0 to 60 seconds. Zero turns off reminders.

Terminal and Rover screens start at 51 columns by 19 rows. Pocket screens start at 26 by 20. Set `-Dinfinite.glyph.terminalWidth=51`, `-Dinfinite.glyph.terminalHeight=19`, `-Dinfinite.glyph.pocketWidth=26` and `-Dinfinite.glyph.pocketHeight=20` before starting the server. Each dimension is limited to 1 through 255. Some programs need room for their menus. `term.getSize()` reports the full size.

On a larger screen, the bottom row shows the range of columns and rows in view. Use Left, Right, Up or Down to pan one page at a time. Each player has a separate view. Auto follows the blinking cursor until you pan. Use Follow to turn that back on. Taps reach Lua with the full screen coordinates. Blank space beyond the screen ignores taps.

Use `-Dinfinite.glyph.screenDistance=18` to set the range at which players in front of a screen receive lettering. The supported range is 16 to 1,024 blocks. Loading the device's area is still required. This setting leaves the eight-block reach for keeping a page open unchanged.

If a busy room updates slowly, the default `-Dinfinite.glyph.displayBandwidth=1000000` lets changed Display walls share one million logical bytes every 50 ms across all worlds. Each wall costs twice its text width times its text height plus 48 bytes, regardless of how many people watch. A 7 by 5 Display costs 118 bytes. The last wall can exceed the allowance and still finish. New writes to a waiting wall replace its queued text without losing its place. Lua and saved state stay current while the open page and the lettering in the world catch up. Set this option to `0` to disable the shared limit. Hytale model packets have their own overhead and per-player delivery limits.

Use `-Dinfinite.glyph.maxNotesPerTick=8` to adjust the number of notes accepted by each Chime per game tick. The minimum is one. When the queue fills, `playNote` returns false. Wait until the next tick before retrying.

## Computer storage for server owners

Two Terminals can edit the same file through a shared Disk Dock. A handle follows a rename on the same drive and keeps its position. Appending always writes at the current end, including data another Terminal just added. If a file is deleted or moved to a different drive, open the destination again. A handle left open on the old file cannot overwrite a replacement.

Each computer has 1,000,000 bytes by default. A Disk has 125,000 bytes. Files and folders cost at least 500 bytes each. The Java property `-Dinfinite.glyph.computerSpace=10000000` sets the internal drive allowance to ten million bytes. The supported range is 500 through 10,000,000 bytes. The same limit applies when mounting a computer in a Dock.

Use `-Dinfinite.glyph.diskSpace=125000` to set the independent limit for writable Disks, also from 500 through 10,000,000 bytes. Lowering a limit leaves older files readable. Move or remove files until the drive has room for new writes. Read `fs.getCapacity(path)` to check the size. Use `disk.getID(side)` to distinguish a numbered Disk from a mounted computer, even when their capacities match.

The editor and Lua support long paths. Each folder or file name keeps its first 255 Latin-1 characters. Use `fs.find("library/*.lua")` to search. Opening a file strips the wildcard characters, so avoid them when naming files. Use `r+` to edit in place and `a` to append at the end. Append handles cannot seek. A seek past the end of a file leaves its size unchanged until a write succeeds.

Glyph limits a full editor or drive path to 32,767 characters and the combined lengths of all stored paths on one drive to ten million characters. The separate Transfer button sends file names up to 128 characters long.

Use `os.date("!%F %T %z", seconds)` for a UTC timestamp and omit the exclamation mark for the server's local time. The lowercase `%z` prints a numeric offset. The uppercase `%Z` gives the calendar identifier ISO. Use `local name, offset = os.zone(seconds)` for the local time-zone abbreviation and offset. Keep the `isdst` field from `os.date("*t", seconds)` when using `os.time` to distinguish a repeated hour.

Use `io.stderr:write("Check fuel")` to show a message in red on colour screens and keep your current ink for the next line. A regular Terminal keeps the same ink. Add `\n` when you want a new line.

For a handle from `fs.open`, use `local line = f.readLine()`. A blank line gives `""` and the end of the file gives `nil` when assigned to a variable. At the end, both `f.readLine()` and `f.read()` return zero values. `f.readAll()` still returns one empty string.

For text, use `local f = assert(io.open("note.txt","w"))`, then `f:write(65)` and `f:close()` to store the digits 65. In binary mode the number 65 writes the byte for A. Save the previous output before redirecting it.

```lua
local old = io.output()
io.output("note.bin")
io.write(65, "z", 255)
io.close()
io.output(old)
```

Lowering the allowance keeps existing files readable. An overfull computer reports zero free bytes and accepts deletions, renames and rewrites that use the same space or less. Move files to another drive or shorten them before adding new ones.

### Keep a folder read-only

Turn on the computer and run `id` in its shell. To protect an existing folder called **field notes** on computer 123, enter `/glyph protect #123 "field notes"` in Hytale chat. This requires `infinite.glyph.protect`. The command must match one powered computer. A file or folder path is relative to that computer's root. Use `/` for the entire internal drive.

- To check a path in Lua, call `fs.isReadOnly("field notes/page")`. A protected folder covers new names inside it. For an existing file, `fs.attributes(path).isReadOnly` also reports the state.
- You can still read or copy the contents to a writable location. Running programs with open files cannot keep writing after the mark takes effect. Moving or deleting a parent containing a protected file also fails.
- Each mounted drive has its own protection. Use the mount name shown on the selected computer, such as `disk2/notes`. Another computer may see the same folder as `disk/notes`. The mark stays on the Disk or docked computer when it moves.
- To remove this mark use `/glyph unprotect #123 "field notes"` with `infinite.glyph.unprotect`. A separately protected file stays read-only. If the command still reports read-only, check its parent folders. ROM and Archive Disks always stay read-only.

## Rover settings for server owners

Rovers use one unit of fuel per move. The standard tank holds 20,000 units and the Gilded tank holds 100,000. The Java properties `infinite.glyph.roverFuelLimit` and `infinite.glyph.gildedFuelLimit` accept capacities from 1 to 100,000.

Use `-Dinfinite.glyph.roverFuel=false` for free travel. Both `turtle.getFuelLevel()` and `turtle.getFuelLimit()` then return the string `"unlimited"`. Check for that value before doing arithmetic. A Rover keeps its existing fuel and leaves fuel items in Cargo. Remove the setting to resume using the tank.

### Registering tools from another mod

An add-on can call `RoverTools.register` with an item ID, tool type, wear policy and optional metadata test. For saved settings, use `RoverTools.Definition.fromBson` and `toBson`. The definition below makes a Copper Pickaxe use one durability per successful action. For ordinary mining it selects blocks with the same shovel tag shown by `turtle.inspect()`. All tools can still cut light plants. The world's normal protection rules apply.

```json
{
  "Item": "Tool_Pickaxe_Copper",
  "Type": "PICK",
  "Wear": "ALWAYS",
  "AttackDamage": 4.5,
  "AllowModified": false,
  "MiningTag": "RoverTool=Shovel"
}
```

Pass the definition and your add-on's read-only metadata test to `RoverTools.register(definition, modified)`. The test returns true for a modified item. Supply it whenever `AllowModified` is false or `Wear` is `WHEN_MODIFIED`. Other wear choices are `ALWAYS` and `NEVER`. An empty mining tag uses the standard tools' rules. Hytale applies the resulting damage to the target and can round fractional values. Close the returned registration when unloading your add-on.

## Radio settings for server owners

Storms keep the usual range by default. These optional Java properties show the defaults for ordinary weather and storms. Each value is in blocks, from 0 to 100000.

```text
-Dinfinite.glyph.radio.range=64 -Dinfinite.glyph.radio.highRange=384
-Dinfinite.glyph.radio.stormRange=64 -Dinfinite.glyph.radio.stormHighRange=384
```

The first value in each pair applies through Y 96. The second sets the range at Y 319 if higher, with a gradual increase between those heights. Weather names containing “storm” use the second pair. Ordinary rain uses the first pair. These settings leave Rift Radios and Data Cables unchanged.

## Optional web services

By default Glyph allows HTTP and WebSocket requests to public addresses and blocks private addresses. Every computer shares the server's policy. Set `-Dinfinite.glyph.httpEnabled=false` to remove web access. Radios, Data Cable and GPS still work. To restrict requests to specific services, set the origins property before starting the server. Replace both example origins with services you control.

```text
-Dinfinite.glyph.origins=https://workshop.example,wss://workshop.example
```

The list grants every computer access to every path at those origins, including write operations. Do not include private admin tools or services with sensitive data. Glyph checks redirect destinations again and removes cookies and authorization headers when the origin changes. Radios, local wired networks and GPS work with web access disabled.

To match a resolved address and port, use the separate `infinite.glyph.destinations` property. Each comma-separated entry specifies a protocol and a numeric IP address or the word `public`. Omit the port to use the protocol default. For example, `-Dinfinite.glyph.destinations=https://public` allows ordinary public HTTPS destinations on port 443. A WebSocket requires its own `ws` or `wss` rule. A numeric rule covers names resolving to that address on the chosen port.

The public option grants much broader access than individual origins. Explicitly setting both lists to empty denies all destinations. Omitting both enables the default public policy. A matching exact origin takes precedence. Destination checks use the resolved address for the connection and the requested host for TLS certificate verification. Use `http.checkURL(url)` to check a URL without downloading it. A successful check cannot guarantee that the service is online.

By default each computer can run 16 HTTP requests and queue another 512. It can also open four WebSockets. Set `-Dinfinite.glyph.httpMaxRequests=16` and `-Dinfinite.glyph.httpMaxWebsockets=4` before startup to change the per-computer limits. Zero requests removes the per-computer cap. The shared limit and queue still apply. The minimum WebSocket count is one. Set `-Dinfinite.glyph.httpWebsocketEnabled=false` to turn off WebSockets separately. Both socket functions then raise `Websocket connections are disabled`, which a Lua program can catch with `pcall`. None of these options grants web access.

`-Dinfinite.glyph.logComputerErrors=false` hides unexpected add-on method exceptions in the server log. Affected Lua calls still fail with `Peripheral call failed`. The default is to log these exceptions. Provider shutdowns and worker failures still appear.

The server shares 32 connections, 64 MiB for active and queued uploads and 96 MiB for decoded downloads awaiting delivery. A single HTTP request can send 4 MiB including headers and receive 16 MiB after decompression. A WebSocket message can contain 128 KiB. Up to 512 writes may be in flight per socket. If the server or Lua heap is short of space a transfer can fail earlier. Always check the returned handle and reason.

Use `-Dinfinite.glyph.httpRules` for extra limits on approved services. Pass the JSON array as one JVM property value. For example, the following value gives one service a 32 KiB download limit, excludes private addresses and allows other approved services under the usual limits.

```json
[
  {"host":"workshop.example","port":443,"max_download":32768},
  {"host":"$private","action":"deny"},
  {"host":"*","action":"allow","max_upload":65536,"max_websocket_message":8192}
]
```

Each option takes its first matching value. A host can be a name with `*` wildcards, a numeric address, a CIDR range or `$private` for local and other special-use addresses. Match a single port with `port`. Set `use_proxy` to true to require the configured relay for a match. Any service already listed in `httpProxyOrigins` still uses its relay. Byte limits of zero leave the shared transport ceilings in effect. Uploads include headers, downloads count decoded bytes, and the socket limit applies to a complete message in either direction.

Leave the property unset to use just the existing approvals. When rules are set a request also needs a matching `allow` action. An empty array or invalid rule table denies access. The rules cannot grant access on their own.

To route selected services through a server proxy, first approve each service with the regular origin or destination settings. List the chosen service origins separately. Use the scheme for each service, including `ws` or `wss` for sockets.

```text
-Dinfinite.glyph.httpProxyOrigins=https://workshop.example,wss://workshop.example
-Dinfinite.glyph.httpProxyHost=relay.example
-Dinfinite.glyph.httpProxyPort=8080
-Dinfinite.glyph.httpProxyType=HTTPS
```

The default proxy origins and host are empty. The port defaults to 8080. Supported proxy protocols are HTTP (default), HTTPS, SOCKS4 (IPv4) and SOCKS5. Choose HTTPS to encrypt the connection to the proxy. The server resolves the destination and sends the selected IP to the proxy. The original service name remains in use for its TLS certificate. If the selected proxy fails, Glyph returns a failed request. Other approved origins still connect directly.

For an authenticated proxy the server can read `GLYPH_PROXY_USER` and `GLYPH_PROXY_PASSWORD` from its environment. SOCKS4 uses only the username. Keep these values out of programs and shared configuration examples.

The optional JVM properties `infinite.glyph.uploadBandwidth` and `infinite.glyph.downloadBandwidth` control the shared rates in bytes per second. Each defaults to 33,554,432. Zero removes that rate limit. The default connection timeout is 30 seconds. A Lua request table accepts `timeout` from 0 through 60 seconds. Zero removes the request timeout. For an open socket, `local message, detail = socket.receive(3)` waits up to three seconds and returns `nil, "Timed out"` on expiry. A successful receive returns the message and whether it was binary.

Use `http.checkURL(url)` to check a destination. Send `wget <url> [file]` to save a file. A compatible text-sharing service can receive a plain-text POST at its base URL and return a paste ID. It should serve that text at the base URL followed by a slash and the ID. Select one with `set pastebin.url <base>`. Use `pastebin get <id> <file>` to save a copy. Sending `pastebin put <file>` shares the entire file with the service. Inspect files before running them. The `run` forms of both commands execute downloaded programs immediately with the computer's access to its peripherals and workshop.

With no custom service, `pastebin get` and `pastebin run` use Pastebin only if the operator allows `https://pastebin.com`. To upload to Pastebin, the policy must allow its HTTPS address and the operator must configure the server environment variable `GLYPH_PASTEBIN_KEY`. Leave it unset to disable this integration's uploads. The plugin sends the key only to the [Pastebin post endpoint](https://pastebin.com/doc_api) and refuses redirects on that request. Anyone with an unlisted paste link can read it. Every script with web access to this service can use the shared upload quota. Use a custom service or leave web access disabled if that is unsuitable.

## Development build

The terminal overlay uses Hytale's own font by default. Some symbols may look different from the block display. For a pack with enough free space in the UI texture atlas, the JVM option `-Dinfinite.glyph.bitmapFont=true` enables the bitmap character tiles. Remove the option if text appears as red crosses.

During a long calculation the worker checks about every 25 ms for another computer waiting to run. When one is waiting, the current program pauses and rejoins the queue. Tabs on the same computer still share one turn. This interval is a scheduling check, with no guarantee of a particular response time.

This module targets Hytale ^0.8.0. Install one copy of each plugin. For the workshop and restart tests, run `./gradlew selfTest -PkineticTest=glyph` in the repository root. The test harness belongs only in disposable test worlds.

The first program starts a shared Java worker using the server's Java installation and a 192 MiB heap limit. `-Dinfinite.glyph.computerThreads=1` controls the number of parallel Lua workers, with a minimum of one. Each starts on demand and uses its own JVM with up to 192 MiB of heap plus overhead. Programs stay on one worker until they shut down. It loads the Cobalt interpreter and the libraries under `src/main/resources/glyph`. Game actions run on the owning world thread. File and IO functions use virtual drives. Scripts have no host shell access. The optional Runic command bridge is described above. A worker failure can interrupt programs sharing that worker.

The server budgets world actions such as Rover movement, looking up peripherals and calling devices. Local startup, file and screen operations remain responsive while other machines wait. `-Dinfinite.glyph.maxMainGlobalTime=10` and `-Dinfinite.glyph.maxMainComputerTime=5` set milliseconds of work per 50 ms across all worlds and per computer. Each setting has a minimum of one millisecond. An expensive call finishes and uses part of the next allowance. The computer keeps its next request and continues polling for events while it waits.

To allow generic storage inspection while hiding its transfer methods, set `-Dinfinite.glyph.disabledGenericMethods=inventory#pushItems,inventory#pullItems,fluid_storage#pushFluid,fluid_storage#pullFluid`. Quote the whole flag in a shell. Omit the suffix to hide a group. Supported groups are `inventory` (including the Field Case), `fluid_storage`, `energy_storage` and `kinetic`. A group with no methods disappears from discovery. Both direct and cable connections follow this setting. A Press retains its printing functions. The setting controls the generic Lua methods. Rover actions, player access and separate add-on methods have their own rules.

Rovers can lift a passenger if there is headroom. Use `-Dinfinite.glyph.roverPush=false` to stop when the destination is occupied. Regenerate the individual Chime sounds with `python tools/sound/glyph.py` using the pack's sound toolchain.

Run these commands from the repository root.

```powershell
.\gradlew.bat :glyph:build
.\gradlew.bat checkMods
.\gradlew.bat selfTest -PkineticTest=glyph
python tools/art/test_glyph_screens.py
python tools/art/test_glyph_motion.py
```

The motion checks follow each item state to its model and animation. Every animated part must exist exactly once on every model that uses it. The checks cover time order, duration, visibility and rotation data. To check the built artifact, set `GLYPH_ASSET_JAR` to the Glyph JAR path before running `test_glyph_motion.py`.

The server test creates two worlds, exercises the hardware and restarts the server to verify the saved workshop. Use `python tools/art/glyph.py` to regenerate the checked-in models, textures, animations, recipes and UI. With FFmpeg on PATH, `python tools/art/glyph_preview.py` renders the local catalogue at `build/glyph/Glyph-Workshop.html`. Run `python tools/art/glyph_rover_preview.py` to render a short movement and tool demonstration at `build/glyph/Glyph-Rover.mp4`.

The server tests verify in-world text packets and audio packets for a simulated player. A local 0.8.3 client also showed the wireless exchange on a Gilded Display and verified touch coordinates, shell input, tab switching, ink selection, Print collection, Disk ejection, Link Port sharing and Rover controls. A test fixture started the Use interactions. Physical key bindings, audio playback, more resolutions and simultaneous viewers still need client checks.
