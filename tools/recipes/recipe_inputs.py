"""Material requirements shared by the processing and Workbench generators."""


def ingredient(item: str, quantity: int) -> dict:
    key = "ResourceTypeId" if item in ("Wood_Planks", "Wood_Trunk", "Sands", "Flowers", "Circuitry_Casing", "Circuitry_Steel_Bars") else "ItemId"
    return {key: item, "Quantity": quantity}
