# Stowage server settings

This is the unreleased build for Infinite API 0.10.0. See the
[preview .4 save warning](../../docs/stowage/parity.md) before opening an old test world.
Keep the entire server save and plugin data together when backing up or restoring.
Use one disposable copy for each migration trial.

Hytale creates `mods/Infinite_Stowage/Stowage.json` in the server's working folder.
Stop the server, make a backup and edit the file. Preserve any other keys. Restart
the server for the changes to take effect.

## Carrying packs

| Key | Default | Meaning |
| --- | ---: | --- |
| `PackLimit` | `0` | No cap. Use 4 for a four-pack pickup limit. The supported range is 0 to 4,096. |
| `SlowPacks` | `false` | Enable a ground speed penalty independently of the pickup limit. |
| `NestedFittings` | `true` | Run an unprotected child's fittings, including existing work orders. |
| `ShareNestedCargo` | `true` | Let the parent's collectors and Refill use unprotected child stock. |
| `FullSpeedPacks` | `3` | Number of packs before the first penalty. The supported range is 1 to 4,096. |
| `PackPenaltyPercent` | `10` | Percentage points lost for each extra pack. The supported range is 1 to 50. Ground speed never falls below half through this setting. |

To reproduce the previous workshop rules, set these four values.

```json
{
  "PackLimit": 4,
  "SlowPacks": true,
  "FullSpeedPacks": 2,
  "PackPenaltyPercent": 10
}
```

This gives two packs at full speed, three at 90% and four at 80%. The pickup
limit covers interactive pickup, walking over drops, lifting a placed pack and
operator recovery. Count the worn pack and one level of nested packs. The server
will keep existing bags when a player moves over the limit through another mod,
a command or a settings change. Dropped items that cannot be picked up remain in
the world and retain their normal expiry rules.

Use the Field kit panel to check the current limit and speed. With the defaults
it displays **No limit** and **100%**. If several players stand on a pack, the
limit check waits until every possible recipient has space.

## Controller discovery and reach

| Key | Default | Effect |
| --- | ---: | --- |
| `ConnectedDiscovery` | `true` | Start newly placed controllers in connected mode. Use `false` for adjacent neighbours and explicit marks. |
| `ControllerRange` | `15` | Radius in blocks for touching stores, connectors, wall links and entrances. Clamped to 4–64. |
| `DrawerRange` | `8` | Radius for explicitly marked item and fluid drawers. Clamped to 1–64. |
| `FittedDrawerRange` | `64` | Radius with one Range Fitting. Clamped between `DrawerRange` and 64. |

Each radius applies along each world axis. Reducing it leaves distant marks and
stock intact but offline. Restore the radius or unlink the store while both ends
are loaded. When both drawer radii are equal, **Fit range** takes no payment.
A saved controller keeps its discovery choice, including adjacent-only saves
from before the setting existed. See [networks](NETWORKS.md) for the controls.

## Drawer sizes and automation

The four array entries apply to the capacity fittings marked 8, 16, 24 and 32
in that order. A wrong-length array falls back to its defaults. Other numeric
settings are clamped to the supported bounds.

| Key | Default | Meaning |
| --- | --- | --- |
| `DrawerFactors` | `[8, 16, 24, 32]` | Multipliers from 1 to 4,096 for item and compacting drawers. |
| `LiquidFactors` | `[4, 8, 12, 16]` | Fluid multipliers from 1 to the old save ceiling of 8, 16, 24 or 32 for the respective fitting. |
| `CompactingMultiplier` | `8` | Sets of 64 bundles or crates, from 1 to 4,096. Base limits are 576 or 5,184 times this value. |
| `DrawerItemBatch` | `4` | Maximum items per pusher, puller or collector operation, from 1 to 256. A single native transfer can be smaller. |
| `DrawerLiquidBatch` | `500` | Maximum mB per pusher or puller transfer, from 1 to 64,000. |

For example, a one-front fluid drawer with the 8 fitting used to hold
256,000 mB. Its default capacity is now 128,000 mB. The whole 256,000 mB
remains withdrawable. Draining 128,001 mB frees one mB for a new deposit.
The same rule protects a paid balance when an operator lowers a multiplier.
Use a stopped-server backup to test any change on a copy before switching.

## Verify a server change

Use `./gradlew selfTest -PkineticTest=stowage` for the default workshop. The
additional argument `-PstowageCarryRules=limit`, `slow` or `both` writes that
policy into a fresh self-test world. The tests cover a fifth and sixth pack,
a change to the player's base speed, an interactive pickup and two drops offered
at once. Test flags have no effect on a player's instance.

See [shared storage and backup files](NETWORKS.md#interrupted-shared-saves),
[creature records](WILDS.md) and [pack controls](PERSONAL.md).
