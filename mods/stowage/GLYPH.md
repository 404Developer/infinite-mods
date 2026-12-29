# A stock alarm with Glyph

Use the matching development builds of Infinite API, Glyph and Stowage. Stowage runs on its own with Infinite API. The stock methods are available when the installed Glyph has the inventory extension.

## Make the connection

1. Put a Glyph Terminal beside a Link Port. Connect a Data Cable to another Link Port.
2. Place a Display and a Store Controller against different sides of the far port. Enable sharing of those sides. Put the drawers beside the controller or link a wall.
3. Put seven copper bars in one store and four in a second. The count should be eleven. At the Terminal run `peripherals` and check the controller and monitor. The controller keeps its ordinary `inventory_…` address.
4. Save this programme and run it. Take two bars from either store and watch the Display. Stop the programme before moving the controller.

```lua
local panel = assert(peripheral.find("monitor"), "Connect a Display")
local copper = "Ingredient_Bar_Copper"
while true do
    local wall = peripheral.find("Stowage_Store_Controller")
    local ok, n = pcall(function() return wall.getStockCount(copper) end)
    panel.clear()
    panel.setCursorPos(1, 1)
    if not ok or type(n) ~= "number" then
        panel.write("OFFLINE")
    elseif n < 10 then
        panel.write("LOW " .. n)
    else
        panel.write("OK " .. n)
    end
    sleep(2)
end
```

The number covers permitted, extractable stock. A closed face, a claim or an unloaded member can reduce it. Zero alone cannot tell you whether a drawer is empty or unavailable. The programme reports the first matching controller. For several walls, choose the intended port with `peripheral.wrap(name)`.

## Read individual variants

```lua
local wall = assert(peripheral.find("stowage"))
local page = 1
repeat
    local stock = assert(wall.getStockPage(page, 8))
    for _, row in ipairs(stock.rows) do
        print(row.name, row.count, row.nbt)
    end
    page = page + 1
until not stock.hasMore
```

| Method | Result |
| --- | --- |
| `getStockPage(page, size)` | One-based page. Omit both arguments for the first 16 rows. A page can hold 1–32 rows. The result includes `page`, `variants` across all pages, `hasMore` and `rows`. A page beyond the end is empty. |
| `getStockCount(name)` | Combined count of the given item ID, including different names, wear and other variants. |
| `getStockCount(name, nbt)` | Count for one exact variant. Pass the returned `row.nbt` unchanged. An empty string selects an unmodified item. |
| `size()`, `list()`, `getItemDetail(1)` | The next ordinary output stack remains one slot. Catalogue rows are never slot numbers. |
| `pushItems(target, 1, amount)`, `pullItems(source, 1, amount)` | Request a normal transfer. Check the returned quantity. Overlapping controller and member inventories cannot transfer into themselves. |
| `tanks()` | On a compatible fluid port, inspect the fluid name, amount and capacity in mB. |

The list sorts by item ID, then by Glyph's opaque variant identifier. Duplicate views of a physical store count once within a controller. The token exposes no raw item data. Each call is a new observation. If another player edits the wall during a listing, rows may move between pages. Use the amount actually moved to settle a request.

A private supply seed, a slot sample and an alternative form of an already counted compression balance provide no extra units. Carried packs are private. Closed sides and denied inventory contacts remain closed for computers. If a server disables generic inventory listing or item detail, Glyph also withholds Stowage's catalogue. The operator can set `-Dinfinite.glyph.disabledGenericMethods=inventory#list` on the server.

See [the Lua and restart trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageGlyphTests.java) and [the API notes](../../docs/standard.md#inventory-catalogues-for-glyph).
