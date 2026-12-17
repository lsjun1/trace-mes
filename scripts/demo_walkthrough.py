"""Synthetic demo through public HTTP API; Python 3 standard library only."""
import json, os, urllib.request
from pathlib import Path

BASE = os.environ.get('MES_URL', 'http://127.0.0.1:8088')
def api(path, body=None, token=None):
    headers = {'Content-Type': 'application/json'}
    if token: headers['Authorization'] = 'Bearer ' + token
    req = urllib.request.Request(BASE + '/api' + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
    with urllib.request.urlopen(req, timeout=120) as r: return json.load(r)

def main():
    password = os.environ['DEMO_PASSWORD']
    admin = api('/auth/login', {'username':'manager', 'password':password})['token']
    operator = api('/auth/login', {'username':'operator', 'password':password})['token']
    run = api('/demo/scenario', {'mode':'gap'}, admin)
    order = run['orderId']
    state = api('/state', token=admin)
    finding = next(f for f in state['findings'] if f['order_id']==order and f['code']=='DATA_GAP')
    entries = [{'bucket': k, 'delta':v} for k,v in finding['details']['candidate'].items()]
    adj = api(f'/orders/{order}/adjustments', {'reason':'통신 공백 시간대 배분 검토', 'evidence':'가상 기준 시나리오 08:45–09:15; 총량 936개 보존', 'estimated':True, 'findingId':finding['id'], 'entries':entries}, operator)
    api(f'/adjustments/{adj["id"]}/review', {'action':'approve','note':'시간 비례 추정임을 확인; 실제 개별 생산시각 복원 아님'}, admin)
    api(f'/orders/{order}/inspections', {'goodQty':920,'badQty':12,'sampleQty':4,'holdQty':0,'note':'합성 전수검사; 실제 측정 결과 아님'}, operator)
    api(f'/orders/{order}/release', {}, admin)
    box = api(f'/orders/{order}/packages', {'qty':460}, operator)
    api(f'/orders/{order}/packages', {'qty':460}, operator)
    api(f'/packages/{box["id"]}/reprint', {'reason':'데모 라벨 손상 재발행'}, operator)
    trace = api('/trace?query='+box['id'], token=admin)
    assert trace['orders'][0]['effective_qty']==936
    for mode in ['reset','spike','gap']:
        api('/demo/scenario', {'mode':mode, 'machineId':'IM-02'}, admin)
    state = api('/state', token=admin)
    selected = next(o for o in state['orders'] if o['id']==order)
    assert [b['effective_qty'] for b in selected['buckets']]==[456,480]
    assert selected['packed_qty']==920
    target = Path(os.environ.get('SNAPSHOT_FILE','review-snapshot.json'))
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text(json.dumps(state,ensure_ascii=False,indent=2),encoding='utf-8')
    api('/auth/logout',{},admin); api('/auth/logout',{},operator)
    print(json.dumps({'result':'PASS','order':order,'raw':936,'effective':936,'buckets':[456,480],'packed':920,'snapshot':str(target)},ensure_ascii=False))

if __name__=='__main__': main()
