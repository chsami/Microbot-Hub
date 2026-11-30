"""Predict inventory slots displaced by an equipment switch."""
def equipment_fits(data,item):
    equipment=data.get('equipment',[])
    if item.get('equipped') or any(i.get('id')==item.get('id') for i in equipment):return True
    slot=item.get('equip_slot')
    if slot is None:return True  # Old packets lack equipment metadata.
    displaced=[i for i in equipment if i.get('equip_slot')==slot]
    if slot==3 and item.get('two_handed'):
        displaced.extend(i for i in equipment if i.get('equip_slot')==5)
    if slot==5:
        displaced.extend(i for i in equipment if i.get('equip_slot')==3 and i.get('two_handed'))
    used={i['slot'] for i in data.get('inventory',[]) if type(i.get('slot')) is int and 1<=i['slot']<=28 and i.get('quantity',1)>0}
    # Equipping frees the source item's inventory slot. Ordinary one-for-one
    # swaps therefore work with a full inventory; weapon+shield -> two-hand
    # needs one additional empty slot.
    needed=max(0,len({i.get('equip_slot') for i in displaced})-1)
    return 28-len(used)>=needed
