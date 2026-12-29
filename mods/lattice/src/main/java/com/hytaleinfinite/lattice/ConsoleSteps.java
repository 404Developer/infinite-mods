package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;

/** Instructions describe the live block under the cursor. They never change its inventory or mode. */
record ConsoleSteps(String title,String first,String second,String third) {
    void show(BlockScreen.View view) {
        view.text("#Purpose",title);
        view.text("#Instruction0",first);
        view.text("#Instruction1",second);
        view.text("#Instruction2",third);
        view.text("#MachineNote","Use the controls on the right. Your bag is below.");
    }

    static ConsoleSteps forDevice(Device d) {
        if (d.provider()) return new ConsoleSteps("Give machines a recipe",
            "Put an encoded pattern in an empty bay.",
            "Point the output at a powered machine.",
            "Request the product from a Terminal.");
        if (d.assembler()) return new ConsoleSteps("Make products from patterns",
            "Connect power and a Pattern Provider.",
            "Leave the trays empty for network orders.",
            "Request a product using Auto-craft.");
        if (d.interfaceUnit()) return new ConsoleSteps("Choose a request slot, then Ctrl-click an item in your bag to keep it stocked.",
            "Pick a slot in the Requests row.","Ctrl-click a sample in your bag.","Watch On hand refill.");
        if (d.kind.equals("Crafting_Monitor")) return new ConsoleSteps("Check this CPU and its current order. Use Held stock to see its ingredients.",
            "Connect Crafting Storage.","Send an order from a Terminal.","Check Held stock while the job runs.");
        if (d.cpuPart()) return new ConsoleSteps("Run automatic crafting jobs",
            "Connect powered Crafting Storage.",
            "Use Auto-craft at a Terminal to send a job.",
            "Open Jobs at the Terminal to track it.");
        if (d.chest()) return new ConsoleSteps("Use a single storage cell",
            "Ctrl-click a cell in your bag.",
            "Use the chest to browse the stored items.",
            "Remove the cell to take the contents along.");
        if (d.rack()) return new ConsoleSteps("Store items and liquids",
            "Ctrl-click a storage cell to fit it.",
            "Use a Terminal to add or take items.",
            "Ctrl-click a fitted cell to take it.");
        if (d.cable()) return new ConsoleSteps("Fit parts and covers to a cable",
            "Choose the face on the right.",
            "Ctrl-click a part or cover to fit it.",
            "Ctrl-click a fitted part to take it.");
        if (d.tunnel()) return new ConsoleSteps("Connect two distant points",
            "Set one end to Sender and one to Receiver.",
            "Match their four address digits.",
            "Connect the source and destination outside.");
        if (d.spatial()) return new ConsoleSteps("Swap the contents of a room",
            "Use Preview field to check the pylon box.",
            "Insert a Spatial Cell that fits the whole box.",
            "Check power and mode before exchanging.");
        if (d.anchor()) return new ConsoleSteps("Keep a network area loaded",
            "Connect power and a channel.",
            "Turn the overlay on to check its boundary.",
            "Check upkeep before leaving the area.");
        if (d.inscriber()) return new ConsoleSteps("Press parts into circuits",
            "Fit the matching press and its material.",
            "Supply power and wait for the press to lift.",
            "Ctrl-click Result to take the part.");
        if (d.condenser()) return new ConsoleSteps("Turn spare items into matter",
            "Fit a memory component in the top slot.",
            "Choose Balls or Singularity before feeding it.",
            "Only insert items you want to consume.");
        if (d.io() && d.mode==1 && Containers.stacks(d.bays()).stream().anyMatch(Cell::creative))
            return new ConsoleSteps("Creative Cell in Fill mode",
                "Void matches deletes matching stock.",
                "Check the filters before you confirm.",
                "Stop void protects future arrivals.");
        if (d.io()) return new ConsoleSteps("Transfer the contents of a cell",
            "Unload sends its contents to the network.",
            "Fill moves network stock into the cell.",
            "Insert at the top. Take finished cells below.");
        if (d.storageBus()) return new ConsoleSteps("Share an external inventory",
            "Aim the bus at a chest or tank.",
            "Choose which transfers are allowed.",
            "Use Filters to restrict what can be stored.");
        if (d.bus()) {
            String purpose=d.formation() ? "Place blocks from storage" : d.plane() ? "Collect blocks into storage"
                : TransferBus.exporter(d) ? "Send stock out of the network" : "Bring stock into the network";
            return new ConsoleSteps(purpose,d.plane() ? "Aim the working face at the target." : "Point the bus at the other inventory.",
                "Use Filters to choose what may move.","Check the signal mode and transfer speed.");
        }
        if (d.emitter()) return new ConsoleSteps("Send a signal at a threshold",
            d.kind.equals("Energy_Emitter") ? "Connect the energy network." : "Ctrl-click an item to monitor it.",
            "Set a threshold with the number controls.","Choose At least or Below and check Now.");
        if (d.toggle()) return new ConsoleSteps("Switch a network connection",
            "Connect cables to both sides of the switch.",
            "Change the signal with a lever.",
            "Check the Terminal on the other side.");
        return switch (d.kind) {
            case "Creative_Energy_Cell" -> new ConsoleSteps("Keep a test network powered",
                "Connect a cable or machine to this block.",
                "The supply runs continuously in Creative.",
                "Other Energy Cells need a separate source.");
            case "Energy_Cell","Dense_Energy_Cell" -> new ConsoleSteps("Store spare power automatically",
                "Connect this cell to a powered cable.",
                "Surplus energy fills the cell.",
                "The cell supplies power when demand rises.");
            case "Energy_Acceptor" -> new ConsoleSteps("Power the network from outside",
                "Place next to a compatible power source.",
                "Run a cable from here to your devices.",
                "Check the network power at the Controller.");
            case "Power_Fibre" -> new ConsoleSteps("Share power between networks",
                "Join two networks with this fibre.",
                "Each side keeps its own storage and channels.",
                "Check power on each side with a Network Tool.");
            case "Resonance_Generator" -> new ConsoleSteps("Generate power without fuel",
                "Connect a cable to power your machines.",
                "Only one runs on a shared supply.",
                "Add another power source for heavy loads.");
            case "Growth_Accelerator" -> new ConsoleSteps("Speed up nearby growth",
                "Supply power through the end caps.",
                "Place a Budding Prism or crop by the coil.",
                "Leave room for crystals or plants to grow.");
            case "Bright_Panel","Illuminated_Panel","Dark_Panel" -> new ConsoleSteps("Light a cable in its own colour",
                "Place the panel beside a powered cable.",
                "Alternatively, fit it to a cable face.",
                "This panel emits light level "+(d.kind.equals("Bright_Panel") ? 15 : d.kind.equals("Dark_Panel") ? 3 : 8)+".");
            case "Quantum_Ring" -> new ConsoleSteps("Build a frame for a Quantum Link",
                "Place eight rings around the centre block.",
                "Put the Quantum Link in the centre.",
                "Connect a cable at the middle of one edge.");
            case "Spatial_Pylon" -> new ConsoleSteps("Mark an edge of a room",
                "Place two or more pylons in a straight line.",
                "Leave no gaps. Supply power and a channel.",
                "Choose Preview field at the Spatial I/O Port.");
            case "Storage_Monitor" -> new ConsoleSteps("Display how much is stored",
                "Press F holding an item or filled vessel.",
                "Read the total on the monitor face.",
                "Press F with an empty hand to clear it.");
            case "Conversion_Monitor" -> new ConsoleSteps("Take or store a stack at the monitor",
                "Press F with a sample to choose the display.",
                "Use an empty hand to take the shown item.",
                "Use a held stack to put it in storage.");
            case "Lab_Dynamo" -> new ConsoleSteps("Test a machine with adjustable power",
                "Connect a machine to a face of the dynamo.",
                "Set how much energy to supply per step.",
                "Choose Switch on to start supplying power.");
            case "Lab_Node" -> new ConsoleSteps("Test one channel on a cable",
                "Place beside a powered cable.",
                "Choose Attach node to request a channel.",
                "Choose Detach node to release it.");
            case "Lab_Builder" -> new ConsoleSteps("Build a test cube above this machine",
                "Ctrl-click a plain block in your bag.",
                "Set the edge length. Clear the space above.",
                "Start the countdown or choose Cancel build.");
            case "Lab_Supply" -> new ConsoleSteps("Select a supply and take a stack. The Creative source refills automatically.",
                "Choose a test item.","Take a stack.","Wait for the refill.");
            case "Charger" -> new ConsoleSteps("Charge one item at a time",
                "Ctrl-click a Prism or tool to charge.",
                "Supply power or turn a nearby Crank.",
                "Take the finished item from Result.");
            case "Crank" -> new ConsoleSteps("Make power by hand",
                "Place the Crank next to the Charger.",
                "Turn it to add energy.",
                "Check the Charger for the finished item.");
            case "Vibration_Chamber" -> new ConsoleSteps("Power the network with fuel",
                "Connect the chamber to a cable.",
                "Ctrl-click fuel in your bag.",
                "Check the remaining fuel and energy.");
            case "Cell_Workbench" -> new ConsoleSteps("Prepare a storage cell",
                "Fit a cell, then add samples or an upgrade.",
                "Check the selected filters before applying.",
                "Ctrl-click the fitted cell to take it.");
            case "Wireless_Access_Point" -> new ConsoleSteps("Link a wireless terminal",
                "Connect the access point to the network.",
                "Ctrl-click a wireless terminal.",
                "Stay inside the range shown on the right.");
            case "Controller" -> new ConsoleSteps("Inspect power and channels",
                "Select a device type to see its load.",
                "Check missing channels and available power.",
                "Change the meter units with the controls.");
            case "Quantum_Link" -> new ConsoleSteps("Join two networks",
                "Complete the ring on both sides.",
                "Fit one matching key at each end.",
                "Supply power to both rings.");
            case "Pattern_Terminal" -> new ConsoleSteps("Choose a recipe and insert a blank. Encode the pattern, then take it from Result.",
                "Insert a blank pattern.","Select a recipe and encode it.","Place the result in a Pattern Provider.");
            case "Pattern_Access_Terminal" -> new ConsoleSteps("Manage patterns remotely",
                "Find a connected provider.","Choose the pattern slot to change.","Move a pattern between it and your bag.");
            case "Light_Detector" -> new ConsoleSteps("Measure light for a signal",
                "Leave the sensing side exposed.","Change the light around the sensor.","Check the signal at the output.");
            case "Pulse_Charge" -> new ConsoleSteps("Prepare a controlled blast",
                "Clear the area and move valuables away.","Check the blast area before arming.","Stand clear after activation.");
            case "Knife" -> new ConsoleSteps("Pick a metal bar. Only a name press needs text in Search.","","","");
            default -> new ConsoleSteps("Check this connection",
                "Check the power and network status above.",
                "Use the right panel to inspect this device.",
                "View connected devices to check the network.");
        };
    }
}
