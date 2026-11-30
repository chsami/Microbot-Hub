"""Choose useful doses from observed stats and the live inventory."""
import re
from healing_rules import healing_needed

POTION_NAME = re.compile(r'^(super combat potion|ranging potion|super restore|sanfew serum|combat potion|super attack|super strength|super defence|magic potion)\(( [1-4]|[1-4])\)$', re.I)
BOOSTS = (
    # LMS can clamp 1 Defence despite a successful super-combat dose. Never
    # spend further combined doses trying to raise Defence alone.
    ('super combat potion', ('attack', 'strength'), 15, 5),
    ('super attack', ('attack',), 15, 5),
    ('super strength', ('strength',), 15, 5),
    ('super defence', ('defence',), 15, 5),
    ('combat potion', ('attack', 'strength'), 10, 3),
    ('ranging potion', ('ranged',), 10, 4),
    ('magic potion', ('magic',), 0, 4),
)


def potion_kind(item):
    if not isinstance(item, dict) or item.get('quantity', 0) <= 0:
        return None
    match = POTION_NAME.fullmatch(str(item.get('name', '')).strip())
    return match.group(1).lower() if match else None


def choose_potion(data, preparing=False,recovering=False):
    skills, inventory = data.get('skills'), data.get('inventory', [])
    if not isinstance(skills, dict) or not isinstance(inventory, list):
        return None
    for stat in ('attack', 'strength', 'defence', 'ranged', 'magic'):
        levels = skills.get(stat, {})
        if any(type(levels.get(key)) is not int or levels[key] < 0 for key in ('base', 'boosted')):
            return None
    items = {}
    for item in inventory:
        kind = potion_kind(item)
        if kind:
            items.setdefault(kind, item)
    # A brew drains offensive stats; restore Magic and other drained stats before boosts.
    drained = [stat for stat in ('attack', 'strength', 'ranged', 'magic')
               if skills[stat]['boosted'] < skills[stat]['base']]
    if drained:
        for kind in ('super restore', 'sanfew serum'):
            if kind in items:
                return dict(item=items[kind], reason='Restore drained '+', '.join(drained))
    # At critical health, restoration can keep attacks usable, but topping
    # boosts back up must not take another turn from fighting or healing.
    if not preparing and data.get('phase')=='COMBAT' and data.get('my_hp',99)<=45:
        return None
    boosts=BOOSTS
    if recovering and data.get('phase')=='COMBAT':
        from combat_rules import weapon_style
        style=weapon_style(dict(name=data.get('weapon_name','')))
        relevant={'RANGED':{'ranged'},'MAGIC':{'magic'},'MELEE':{'attack','strength'},'SPEC':{'attack','strength'}}.get(style,set())
        boosts=sorted(BOOSTS,key=lambda boost:not relevant.intersection(boost[1]))
    for kind, stats, percent, flat in boosts:
        if kind not in items:
            continue
        if not preparing and not recovering and data.get('phase')=='COMBAT':
            from combat_rules import weapon_style
            style=weapon_style(dict(name=data.get('weapon_name','')))
            relevant={'RANGED':{'ranged'},'MAGIC':{'magic'},'MELEE':{'attack','strength','defence'},'SPEC':{'attack','strength','defence'}}.get(style)
            if relevant is not None and not relevant.intersection(stats):continue
        for stat in stats:
            base, current = skills[stat]['base'], skills[stat]['boosted']
            if stat == 'defence' and base <= 1:
                continue
            target = base + base * percent // 100 + flat
            # Pre-pot/brew recovery replaces a lost boost. Ordinary combat
            # repots only at/below base, avoiding doses for natural -1 decay.
            if current < target - 1 and (preparing or recovering or current <= base):
                return dict(item=items[kind], reason=f'{stat}: {current}/{base}; boost target {target}')
    return None


def dose_changed(items, before):
    if not isinstance(items, list):
        return False
    item = next((item for item in items if isinstance(item, dict) and item.get('slot') == before['slot']), None)
    # Dose count changes the item ID/name, even though inventory quantity remains one.
    return item is None or item.get('id') != before['id'] or item.get('quantity', before['quantity']) < before['quantity']


def dose_total(items,name):
    """Count doses by potion kind across slots; gear can reuse a clicked slot."""
    before=re.fullmatch(r'(.+)\(([1-4])\)',str(name).strip(),re.I)
    if before is None:return None
    kind=before.group(1).strip().lower()
    total=0
    for item in items:
        match=re.fullmatch(r'(.+)\(([1-4])\)',str(item.get('name','')).strip(),re.I)
        if match and match.group(1).strip().lower()==kind:
            total+=int(match.group(2))*max(0,item.get('quantity',0))
    return total


def post_kill_potion(data):
    if data.get('post_kill_loot_window') is not True or data.get('combat_engaged') is not False:
        return None
    allowed={'super combat potion','combat potion','ranging potion','super restore','sanfew serum'}
    filtered=dict(data,inventory=[item for item in data.get('inventory',[]) if potion_kind(item) in allowed])
    return choose_potion(filtered,preparing=False)


BREW_NAME=re.compile(r'^saradomin brew\(([1-4])\)$',re.I)

def choose_brew(data):
    from live_inventory import choose_food
    hp=data.get('my_hp')
    if (data.get('phase') not in ('COMBAT','LOOTING','NAVIGATING') or type(hp) is not int
            or not healing_needed(data) or choose_food(data.get('inventory',[])) is not None): return None
    for item in data.get('inventory',[]):
        if (BREW_NAME.fullmatch(str(item.get('name','')).strip()) and item.get('quantity',0)>0
                and type(item.get('slot')) is int and 1<=item['slot']<=28): return item
    return None
