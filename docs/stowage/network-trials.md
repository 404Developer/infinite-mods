# Stowage and Lattice network trials

The combined `feature/stowage-lattice` branch exercises the real Storage Bus, a CPU and a live Stowage wall in a disposable 0.8.3 world. The first boundary and scale run used the 193-item workshop and the Lattice branch based on [4b724e0](https://github.com/404Developer/infinite-mods/commit/4b724e0d8744f428bef2fb580218601b732157e7). It passed 976 checks on the first boot and 317 on the second. These are automated server observations for the combined development code. They do not certify an unmodified Lattice build or a graphical client.

Run the two boots in this checkout with JDK 25 and matching game assets.

```
./gradlew selfTest -PkineticTest=stowageLattice
```

The `stowageLatticeFreeze.log` and `stowageLatticeResume.log` files under `build/selftest-server` contain the results. Compare the jar list in `stowageLattice.jars.sha256` before comparing results across installations.

## Transactions

- A mounted compression group holds one bar and one crate. The catalogue quotes 82 bars. The 81-unit preview leaves it unchanged. Payment leaves one, with 64 separate torches untouched. Neither a crate nor a bundle appears as additional spendable stock.
- [The boundary trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageBoundaryTests.java) stores 19 copper through a controller into a drawer over a section boundary. After a real restart, the test unloads the remote section. Old handles and both bus directions fail. Further queries leave the section asleep. Explicitly loading it restores 19 and the original handle stays expired.
- [The contention trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageContentionTests.java) creates three separate connected walls. One copper bar remains after the player gets a Restock quote. A pipe, a Lua Rover, the player and an assembler then attempt to take it. Staggering the first action varies the order. The bar went to the CPU at one store, the pack at 64 and the Rover at 256. The pipe was active and received no bar in this run. A repeated confirmation never paid twice. A waiting CPU kept no Fibre and a paid cancellation refunded only its own ingredients.

## Cost of observing a wall

The test takes 40 idle tick intervals and 40 changes per wall, then repeats after restart. Each busy tick alternates inserting and withdrawing one iron bar. A fresh bus count must follow every edit. Measurements include normal server activity and concurrent work on the host. Wall time between ticks includes the server's own pacing. CPU time is counted for the world thread. The save column is the encoded BSON size of the controller and its cabinets, excluding chunks, companion machinery and filesystem overhead.

| Run | Stores | Idle tick p50 / p95 ms | Busy tick p50 / p95 ms | Mean CPU idle / busy ms | Catalogue p50 / p95 ms | Changes seen | BSON bytes |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| First | 1 | 33.237 / 36.016 | 33.248 / 34.757 | 4.688 / 5.469 | 0.221 / 0.443 | 40 | 551 |
| First | 64 | 33.357 / 34.381 | 33.467 / 35.364 | 3.516 / 5.859 | 0.607 / 1.141 | 40 | 16,679 |
| First | 256 | 33.457 / 64.222 | 33.959 / 55.713 | 1.563 / 3.906 | 1.670 / 7.472 | 40 | 65,831 |
| Reload | 1 | 33.459 / 34.761 | 33.556 / 37.837 | 1.563 / 2.734 | 0.238 / 0.381 | 40 | 551 |
| Reload | 64 | 33.464 / 34.643 | 33.429 / 34.307 | 0.781 / 2.344 | 0.538 / 0.889 | 40 | 16,679 |
| Reload | 256 | 33.787 / 34.867 | 33.533 / 34.246 | 1.172 / 3.516 | 1.416 / 1.684 | 40 | 65,831 |

At 256 stores, the unoptimised test recorded 2,560 member permission calls in 40 idle ticks and 1,536 after restart. A pipe connection query now stops at the first authorised face. A storage bus can use an optional change stamp. A policy, shared channel or fluid route may change independently, so a dynamic stamp still wakes active consumers. The repeat recorded ten idle member checks before and zero after the pipe was removed and the server restarted. Busy catalogue reads still validate every accessible path. Permissions cannot be cached for a transfer.

These short runs reveal avoidable work. Longer real-server measurements against an empty control world and a populated player save are still needed. See the [full compatibility plan](compatibility.md).
