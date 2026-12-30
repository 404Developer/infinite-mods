# Upgrade a packed store

![Gold Kit](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Gold_Kit.png)
![Input Filter](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Input_Filter.png)
![Field Travel Trunk](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Travel_Trunk.png)

## In your inventory

1. Craft a kit for the tier you want, or choose a fitting to install. Hold it in the active belt slot and press **Primary**.
2. Click the destination in your belt or pockets. Select one chest, barrel, limited barrel, Travel Trunk or pack. Split stacks of empty boxes first.
3. Check the destination slot, name, cargo pages, capacity and price. **Clear selection** lets you start again. Closing the preview costs nothing.
4. Press **Confirm and pay**. The upgraded item stays in its original slot. Each successful order spends one kit or one fitting. Reopen the picker for a second purchase.

An Iron Kit upgrades a Field or Copper box to Iron directly. A higher kit can skip any number of lower grades. The same rule applies to a paid packed store. A sealed item keeps its contents, name, finish, fittings, slot settings and locks. A plain empty box stays plain. Each limited-barrel compartment keeps its own stock even when its slots move.

| Destination | Kit ID | Chest, barrel or trunk slots | Store sockets |
| --- | --- | ---: | ---: |
| Field | `Stowage_Field_Kit` for native conversion only | 27 | 1 |
| Copper | `Stowage_Copper_Kit` | 45 | 1 |
| Iron | `Stowage_Iron_Kit` | 54 | 2 |
| Gold | `Stowage_Gold_Kit` | 81 | 3 |
| Cobalt | `Stowage_Cobalt_Kit` | 108 | 4 |
| Adamantite | `Stowage_Adamantite_Kit` | 132 | 5 |

A fitting goes to the first free compatible socket. A loaded pack may have too little spare room for a fitting that occupies cargo rows. Open **Fittings** on a placed store or pack. Select a socket, move it with **<** or **>**, change its filter or use **Pause** and **Enable**. Right-click a store socket to recover its fitting. On a pack, return to **Move** and click the occupied socket. A paused processing order keeps its host. Use **Stop** in the [processing controls](PROCESSING.md) before detaching its fitting. Paid heat and saved selections stay on that fitting.

## At a placed store

- With a higher kit in hand, use **Secondary** on the store, then confirm. A joined chest needs two identical kits and both halves must be loaded and accessible. The preview shows the selected half and the total slot change. Check lid clearance.
- To convert an eligible native small chest, use **Secondary** with a Field or higher kit and select the new shape in the [conversion screen](WORKSHOP.md). Keep the native inventory closed.
- With a fitting in hand, **Secondary** on the actual host installs it immediately. Aim at the half that should own it. This works on compatible physical stores, placed packs and ordinary cistern banks. The Portable Anvil (`Stowage_Portable_Anvil`) and Portable Smithy (`Stowage_Portable_Smithy`) need a pack. Drawer hardware and liquid drawer fittings retain their own controls. At a store or pack that has reached its stack-fitting limit, the usual capacity replacement rules apply. The inventory picker and direct cistern installation need an empty socket. A reduction that would strand stock is refused.
- To move a loaded chest or barrel, unlink it and split any pair first. Use the existing packing control with one Packing Tape or Reinforced Tape. The portable upgrade needs no additional tape. Use the [column controls](COLUMNS.md) for cistern tier changes and column moves. Place the result to connect pipes. An old port cannot keep editing the newly placed store.

## Stash into a Travel Trunk

Hold the trunk and use **Primary**. Click supplies to put them in or cargo to take it out. Right-click moves one. Right-click another trunk in your inventory to view it without nesting it. **Return to held trunk** restores the original target.

From **All packs**, click ordinary supplies first, then a Travel Trunk in the belt or pockets. Right-click the supplies for one. The quick transfer respects the input filter and available room. It never spends excess on disposal. A direct deposit on a trunk can still use a separately armed manual disposal rule. Break a placed Travel Trunk to lift its contents in one item.

## What stays protected

Use plain kits. The picker only operates on individual items in the player's own belt and pockets. Wearable slots, inner inventories, linked channels, unreadable stores and recovery receipts are excluded. Resolve any missing definitions before trying again. A store with an unfamiliar envelope is left untouched. If a definition lowers a stack limit, the excess remains available for withdrawal. No new items can be added to an overfull balance.

The 216 item IDs and 172 Workbench bills are unchanged. Native recipe lookup can recognise an item ID without reading its contents. The cost of a kit belongs at the Workbench. The selected box and its saved inventory belong to the separate confirmation step. This keeps the upgrade attached to the exact paid item without making loaded boxes generic ingredients. The existing Echo recipe still requires a plain drawer.

A changed slot, stock balance, fitting provider or permission can invalidate a preview. Check the destination and reopen the picker. If an inventory listener changes the target during payment, the payment is returned through the usual player recovery path. Newly crafted equipment can gain a charge display on its first inventory update. If you see **Your inventory changed** when charging a drill, check the refreshed item and select it again. The refused click spends no energy.

## Server checks

The 0.8.3 inventory checks cover 105 higher-tier combinations, including all four limited-barrel layouts. A balance of 10,000 tagged items and 50 of a second item survived a paid jump to Adamantite after changing the maximum stack size to 200, 50 and 1. The test withdrew the entire balance and rejected new stock while over capacity.

The focused two-boot trial passed 271 checks and six after restart. It followed a named cedar barrel with 148 tagged stones and a paid ×8 fitting through packing, a Field-to-Gold pocket upgrade, placement and a Cobalt upgrade. It checked a late claim veto, a repeated confirm, a slot moved during payment, a switched trunk, an anvil in a placed pack and 117 mB of water in a fitted cistern. The native material removal test used the real Echo recipe with a locked drawer carrying 37 tagged stones. It left the loaded drawer intact through payment and restart.

The follow-up included direct and automatic charging and pump service. The focused seven-mod run passed 310 checks and eight after restart. Its first click on a changed Electric Drill left the drill at zero and the pack at 2,048 energy. The fresh click gave the drill 512, kept its label and left 1,536 for three service pulses. With only Stowage and the API installed the focused run passed 308 checks and eight after restart.

The login packet test counted 216 Stowage items. The server tests exercised the menu events and checked the installed Primary and Secondary interaction types. Physical aim and the layout at different desktop scales still need a client check.
