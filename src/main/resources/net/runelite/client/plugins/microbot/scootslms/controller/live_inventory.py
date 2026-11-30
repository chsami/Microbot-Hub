"""Select food using actual bridge items, never a fixed slot list."""
FOOD_NAMES = ('shark', 'anglerfish', 'monkfish', 'manta ray', 'sea turtle', 'cooked karambwan')


def choose_food(items):
    if not isinstance(items, list):
        return None
    for name in FOOD_NAMES:
        for item in items:
            if (isinstance(item, dict) and str(item.get('name', '')).lower() == name
                    and isinstance(item.get('quantity'), int) and item['quantity'] > 0
                    and isinstance(item.get('slot'), int) and 1 <= item['slot'] <= 28):
                return item
    return None


def food_changed(items, before):
    if not isinstance(items, list):
        return False
    item = next((item for item in items if isinstance(item, dict) and item.get('slot') == before['slot']), None)
    return item is None or item.get('id') != before['id'] or item.get('quantity', before['quantity']) < before['quantity']
