"""Compact Hytale state tables for blocks whose appearance is selected by the server."""


def visual_states(block_id, definitions):
    """Keep each selectable name on the base and only the current name on each generated block.

    With an inherited Definitions table, N variants send N copies of the N sibling
    names to every joining client. An explicit reference to the same generated
    asset preserves the save ID and current state. Hytale supplies the default link.
    Blocks.setState resolves changes of appearance through the original block.
    """
    for name, state in definitions.items():
        if "State" in state:
            raise ValueError(f"{block_id}.{name} already defines transitions")
        state["State"] = {"Definitions": {name: f"*{block_id}_State_Definitions_{name}"}}
    return {"Definitions": definitions}
