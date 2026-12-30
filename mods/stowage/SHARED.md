# Shared storage after an interruption

Use these steps for a linked chest, barrel, drawer, pack or Echo Drawer. Every
view of a channel shares the same inventory and the same recovery status. See
[Networks](NETWORKS.md) for normal linking, transfers and permissions.

## When a view says Needs recovery

Stop using the affected endpoints. Report the world, location or pack and the
time of the last transfer to an operator. Keep the original shells, packs and
machines together. Replacing a shell or clearing a tool cannot settle a payment.
An unavailable channel cannot be reset or forgotten as a retired link.

An operator with `stowage.channel.recover` can inspect the bank from the server
console or in game. The permission is checked again when the command runs.

| Command | Result |
| --- | --- |
| `/stowagerecovery` | Checks the bank files and shows the receipt fingerprint and first five affected channel IDs. |
| `/stowagerecovery 2` | Shows the next page. The channel screen gives authorised operators the first eight digits of the relevant ID. |
| `/stowagerecovery <full-channel-UUID>` | Checks one account. A payment hold remains closed. An unreadable account can reopen if its exact saved document now validates with the original providers. |

**Unreadable** means the saved tray could not be decoded. These accounts are
discovered when accessed. Restore the original item definitions and compatible
mods, then check the full ID. Stowage checks every file, the ID, membership,
schema, saved tray and round trip before serving a previously unreadable account.
Other payments retain its original document. If a payment hold also applies, it
takes precedence.

**Held** means the server cannot prove how the other inventory was saved.
Record the full channel UUID and receipt fingerprint. A complete journal row
also identifies the last operation, its code path and the revision change.
Here `port` means a direct replacement and `inventory` means a checkout with
a callback. Routed machines can use that second path too. A torn tail is flagged. Older and compacted checkpoints may only have
the checkpoint receipt. Keep the log and any `*.held` files. An archived row
is evidence of a proposed change. It cannot prove the external payment.

**Bank unavailable** means the bank as a whole cannot currently be verified.
Check the server log for the path and cause. An unchanged live bank can resume
after a transient access problem once every expected file verifies exactly.
Preserve all files if any payment or checkpoint may be incomplete.

### Recovering an uncertain transfer

1. Stop the whole server. Keep an untouched copy of the complete affected
   installation, including all plugin data, worlds, player inventories and logs.
2. Restore a **matching backup from a clean stop** in a separate instance.
   Restore the directories together, including their original mod versions.
   A stopped snapshot also rolls back unrelated progress since that snapshot.
3. Verify every involved player, machine and view, including remote worlds.
   Confirm quantities, metadata and permissions before resuming play. Keep the
   incident copy until the recovery is verified.

Never delete a session marker, copy just the ledger, splice journals or repeat a
suspected payment. If no coherent snapshot exists, leave uncertain balances
closed and keep the evidence. There is no force-unlock or replay command.

## What the files prove

The data lives under `mods/Infinite_Stowage`. The first payment on an account
in a session, membership changes and multi-account changes use the full
checkpoint protocol. Stowage stages both directions, forces the new files,
installs them and compares the bytes before asking an inventory to pay.
The existing files and formats remain usable.

| File | Role |
| --- | --- |
| `Channels.bson` | The full checkpoint. A version 1 bank is read unchanged and migrates on its first accepted edit. |
| `Channels.bson.session` | The IDs with potentially independent external saves. A subsequent clean stop preserves older unresolved IDs. |
| `Channels.bson.receipt` | The version 2 checkpoint receipt binds the exact ledger and session bytes, including the absence of a marker. The command shows the first 24 hex characters of the receipt's SHA-256 digest. |
| `Channels.bson.journal` | Ordered single-channel changes since the last checkpoint. Store it with the bank. |
| `Channels.bson.journal.*.held` | Interrupted evidence set aside before new work uses the journal name. The server logs the archive path. Preserve it as private inventory data. |

A repeated single-channel checkout can append a row only after its ID is already
in a durable, receipted session marker. Each SCJ1 row carries the sequence,
operation UUID, channel UUID, payment path, expected and proposed revisions,
and both complete channel images including membership and tagged items. A
SHA-256 chain starts at the current receipt. These checks detect accidental
damage and reordering. Administrators must still protect the directory and
backups against replacement.

The caller waits for a synchronous write and full byte comparisons on both
sides of the write. Inventory callbacks run after the durable proposal. A
declined payment restores and verifies the exact previous prefix. An ambiguous
callback prevents further use of that account. Failure to establish the scope
of a file fault can suspend the entire bank. The owning game threads retain
their existing access checks. No inventory change is acknowledged from a queue.

The journal is bounded by the smaller of 1 MiB and 1/128 of the JVM heap.
Compaction checks the latest proposed images against the in-memory records,
writes a verified full checkpoint with the marker still present, and only
then retires the rows. A normal shutdown clears the current session's
confirmed IDs after compaction. A lock-only change made on the shared screen
uses the saved tray itself, has no external payer and creates no new payment
hold. It cannot clear an existing hold.

A missing journal after interruption still leaves the receipted IDs closed.
A valid prefix or a terminal image already included in a checkpoint can
establish which accounts were affected. The independent marker remains
authoritative even if the count returned to its starting value. A conflicting
chain, orphaned journal or mismatched checkpoint prevents loading the bank.
A complete, mutually consistent rollback of every file cannot be detected by
the files themselves.

The item-port interface provides no durable transaction ID acknowledged by
the other inventory. A server can stop between either side's save, including
after a successful synchronous return. The same journal can therefore
correspond to two different states of the player or machine. Replaying or
assuming success would risk a duplicate or loss. No recovery step here
assumes atomic commits across worlds, players or filesystems.

## Repeating the checks

With JDK 25 and the matching Hytale 0.8.3 server and assets, run from the
repository root.

```powershell
.\gradlew.bat :stowage:check
.\gradlew.bat selfTest -PkineticTest=stowageRecovery
.\gradlew.bat selfTest -PkineticTest=stowageFileFaults
```

[Journal checks](src/inventoryChecks/java/com/hytaleinfinite/stowage/ChannelJournalChecks.java)
use fresh temporary banks. They cover version 1 migration, refusing and
throwing payers, missing providers, tagged items, refusing a stale
revision, partial writes, a lost acknowledgement, a failed compaction,
interruption after the compacted ledger arrives, saturation, an orphaned
journal, reordered or repeated data and restoration. They also exercise the
portable file path. No test fills a disk or changes real permissions.

The Windows optimisation uses optional JDK file-sharing options. The journal
handle denies replacement while live. Checkpoint handles deny writes and
replacement only while comparing a row, and are released before an inventory
callback. Without these options Stowage reopens the paths for comparison.
The portable path can have different latency. The Windows options produce
JDK internal-API warnings during compilation.

[ChannelBenchmarks](src/inventoryChecks/java/com/hytaleinfinite/stowage/ChannelBenchmarks.java)
is a separate JVM entry point. After building the checks and jars, set
`$server` to the installed `Server\HytaleServer.jar` and use the matching
built API and Stowage jars. For example, on Windows run

```powershell
.\gradlew.bat :api:jar :stowage:jar :stowage:inventoryChecksClasses
$checks = 'mods/stowage/build/classes/java/inventoryChecks'
$api = 'api/build/libs/Infinite-API-0.10.0.jar'
$mod = 'mods/stowage/build/libs/Infinite-Stowage-0.9.0.jar'
java -cp "$checks;$api;$mod;$server" com.hytaleinfinite.stowage.ChannelBenchmarks
```

## Evidence on this Windows host

Hytale 0.8.3 and JDK 25 were used in disposable worlds. The standalone
inventory suite passed 12,699 checks. Copies of the preview .4 benchmark's
1-, 16- and 64-channel saves reopened with exact item identities. Reads
left their bytes unchanged, then five new deposits survived another boot
in each bank. The old interrupted account stayed held over three restarts.

The unchanged preview benchmark took 13.9, 14.8 and 20.0 ms per accepted
item here on .4. The same benchmark with the new code measured 0.8, 0.5
and 0.5 ms. Its file-size reading occurs before final compaction. The more
detailed fixture below first closes and reopens the seeded bank, so all
collateral inventory is in the full checkpoint.

### Synchronous payment timings

Each fresh JVM performed 20 warm-ups and then 150 accepted one-item Echo
deposits per size. The other channels each held 108 different full stacks.
The fixture verifies the entire stock after shutdown and reload. Caller time
starts at cloning the tray, as in the preview benchmark. It includes
validation, encoding, synchronisation, synchronous disk completion, both
byte comparisons and publication. All figures are milliseconds, except
checkpoint bytes. Runs are listed in execution order.

| Run | Channels | Bytes | Mean | p50 | p95 | Max | Total for 150 | Mean with lookup | First edit | Close |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 1 | 466 | 0.838 | 0.791 | 1.162 | 1.392 | 125.666 | 1.071 | 32.280 | 29.583 |
| 1 | 16 | 190066 | 0.526 | 0.507 | 0.672 | 0.804 | 78.938 | 0.714 | 18.524 | 28.669 |
| 1 | 64 | 796786 | 0.487 | 0.473 | 0.608 | 0.815 | 73.076 | 0.654 | 20.218 | 38.693 |
| 2 | 1 | 466 | 1.425 | 0.793 | 1.258 | 50.969 | 213.724 | 1.655 | 28.666 | 27.638 |
| 2 | 16 | 190066 | 0.534 | 0.514 | 0.698 | 0.820 | 80.102 | 0.719 | 17.775 | 26.753 |
| 2 | 64 | 796786 | 0.488 | 0.480 | 0.616 | 0.689 | 73.247 | 0.655 | 20.796 | 36.736 |
| 3 | 1 | 466 | 0.751 | 0.700 | 1.080 | 1.407 | 112.581 | 0.956 | 30.213 | 28.557 |
| 3 | 16 | 190066 | 0.549 | 0.532 | 0.737 | 0.888 | 82.336 | 0.738 | 19.641 | 28.588 |
| 3 | 64 | 796786 | 0.533 | 0.520 | 0.644 | 1.154 | 79.898 | 0.720 | 21.498 | 39.510 |

Run 1 broke down as follows. Validation includes snapshot and schema checks.
Encoding includes checksums and constructing the journal record. Writing
includes the durable append and updating its comparison buffer. The two
verification columns include opening and releasing file handles.

| Channels | Clone and offer | Validate | Encode | Verify before | Write | Verify after | Publish |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 0.052 | 0.149 | 0.141 | 0.255 | 0.159 | 0.078 | 0.004 |
| 16 | 0.016 | 0.064 | 0.046 | 0.200 | 0.129 | 0.068 | 0.003 |
| 64 | 0.010 | 0.037 | 0.026 | 0.203 | 0.126 | 0.083 | 0.002 |

The additional 1,024 accepted edits at 64 channels include lookup, a cold
payment and two capacity rollovers. Each run used 1,021 journal rows and
three full edits. The third run reached 1.006 ms at p95. Cold writes and
checkpoint compaction can still occupy a game thread for tens of milliseconds.

| Run | Mean | p50 | p95 | Max | Total |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 0.779 | 0.673 | 0.838 | 40.114 | 797.772 |
| 2 | 0.812 | 0.702 | 0.894 | 39.640 | 831.270 |
| 3 | 0.846 | 0.721 | 1.006 | 38.459 | 866.200 |

### Interrupted worlds and file faults

The strict [server fixture](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageRecovery.java)
used two actual world threads. It passed Seed 59, Interrupt 773, Quarantine 8,
Recheck 7, Restore 4 and Resume 4. The test includes the real command manager
with permission granted and denied. In 256 competing rounds, 512 accepted
moves took 525 attempts. Summed caller time across both worlds was 1,095.594 ms,
mean 2.139, p50 2.004, p95 2.946 and maximum 27.362 ms. This includes resolving
ports, route checks, contention and retries. **The sub-millisecond mean applies
to the single-writer benchmark. Concurrent world traffic exceeded it.**

The driver forcibly stopped only its disposable child after a further debit
from ten copper to seven. The one affected ID stayed closed on both worlds
through successive boots, while the shared chest and pack remained usable.
The retained 648,704-byte journal contained 512 distinct ordered operation
IDs. An independent read checked each checksum, previous row hash and image
transition. The restored stopped snapshot allowed one withdrawal and both
views then showed nine after another boot.

The separate file-fault run passed Seed 59, Probe 17, Blocked 3 and Settled 3.
A missing marker, older same-length ledger and truncated receipt each suspended
old and new ports. A restart without the receipt also refused access. Exact
restoration preserved the paid Echo, chest and pack counts of nine, eleven
and ten. Both suites used the same API, Stowage and test jars. These trials
exercise process interruption and file faults. They do not establish device
behaviour during power loss, graphical client behaviour or timings on other
filesystems.
