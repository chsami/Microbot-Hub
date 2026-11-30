"""Offline tape inspection only: no client imports or game actions."""
import argparse
import gzip
import json
from collections import Counter
from timing_review import TimingReview

def review(path):
    timing=TimingReview()
    result={'schema':1,'states':0,'timing_events':0,'complete':False,'truncated':False,
            'dropped':0,'writer_errors':0,'ticks':[],'activities':Counter(),
            'evidence_note':'Counters are observations, not accepted inputs, damage attribution or proven wasted ticks.'}
    last_tick=None
    with gzip.open(path,'rt',encoding='utf-8') as source:
        for line in source:
            row=json.loads(line);kind=row.get('kind');payload=row.get('payload',{})
            result['dropped']=max(result['dropped'],row.get('dropped',0))
            result['writer_errors']=max(result['writer_errors'],row.get('writer_errors',0))
            if kind=='start':result['build_id']=payload.get('build_id')
            elif kind=='state':
                result['states']+=1;tick=payload.get('game_tick')
                result['activities'][payload.get('activity','unknown')]+=1
                if type(tick) is int:
                    if last_tick is not None and tick>last_tick+1:result.setdefault('sample_gaps',[]).append([last_tick,tick])
                    last_tick=tick
                    if not result['ticks']:result['ticks']=[tick,tick]
                    else:result['ticks'][1]=tick
                result['last_observed_state']=payload
            elif kind=='timing':
                result['timing_events']+=1
                prefix='[SWAP TIMING]' if payload.get('family')=='swap' else '[TICK ENGINE]'
                timing.consume(prefix+' '+json.dumps(payload))
            elif kind=='limit':result['truncated']=True
            elif kind=='end':result.update(complete=True,report=payload.get('report'),end_reason=payload.get('reason'))
    result['sample_gaps']=result.get('sample_gaps',[])[:100]
    result['timing_summary']=timing.summary()
    return result

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('tape')
    parser.add_argument('--tick',type=int,help='Print recorded state and decision events at this tick')
    args=parser.parse_args()
    if args.tick is None:print(json.dumps(review(args.tape),indent=2))
    else:
        with gzip.open(args.tape,'rt',encoding='utf-8') as source:
            for line in source:
                row=json.loads(line);payload=row.get('payload',{})
                if payload.get('game_tick',payload.get('tick'))==args.tick:print(json.dumps(row,indent=2))
