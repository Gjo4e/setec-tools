"""Daily public SETEC catalog price observations. No product content is persisted."""
import asyncio, datetime, json, pathlib, re, collections, sys
from playwright.async_api import async_playwright

ROOT=pathlib.Path(__file__).resolve().parent
DATA=ROOT/'data'
SEARCH='https://search.sp.solslab.dev/indexes/products/search'
BASE="status = 'published' AND is_web_active = 'true'"
PAGE=100
CAP=1000
def dump(path,obj):
    path.write_text(json.dumps(obj,ensure_ascii=False,separators=(',',':'),sort_keys=True)+'\n',encoding='utf-8')
def shard(code): return code[:2].ljust(2,'0')
def price(h):
    v=h.get('variants') or []
    if not v:return None
    n=(v[0].get('calculated_price') or {}).get('calculated_amount')
    return n if type(n) in (int,float) and 0<n<=100000000 and int(n)==n else None
def club(p):
    for x in p.get('price_lists') or []:
        if (x.get('price_list') or {}).get('role')=='club':
            return (x.get('prices') or {}).get('amount')
    return None
def category_handles(raw):
    out=set()
    def visit(x):
        if isinstance(x,list):
            for y in x:visit(y)
        elif isinstance(x,dict):
            if isinstance(x.get('slug'),str):out.add(x['slug'])
            for k in ('categories','children','subcategories'):visit(x.get(k))
    visit(raw.get('categories',[]))
    return sorted(out)
async def collect():
    async with async_playwright() as pw:
        browser=await pw.chromium.launch(headless=True)
        ctx=await browser.new_context(locale='mk-MK')
        page=await ctx.new_page()
        auth={}
        async def observe(req):
            if req.url==SEARCH:
                h=await req.all_headers()
                if h.get('authorization','').startswith('Bearer '):auth['Authorization']=h['authorization']
        page.on('request',observe)
        await page.goto('https://www.setec.mk/',wait_until='domcontentloaded',timeout=60000)
        for _ in range(40):
            if auth:break
            await asyncio.sleep(.5)
        if not auth:
            await page.goto('https://www.setec.mk/search-result?q=tv',wait_until='domcontentloaded',timeout=60000)
            for _ in range(40):
                if auth:break
                await asyncio.sleep(.5)
        if not auth:raise RuntimeError('Public search session unavailable')
        async def search(filters,page_no=1,size=PAGE):
            body={'q':'','filter':' AND '.join([BASE]+filters),'hitsPerPage':size,'page':page_no,'matchingStrategy':'all','attributesToRetrieve':['external_id','handle','variants.calculated_price']}
            for attempt in range(3):
                await asyncio.sleep(.45)
                try:
                    r=await ctx.request.post(SEARCH,headers=auth,data=body,timeout=25000)
                    if r.ok:
                        j=await r.json()
                        if isinstance(j.get('hits'),list) and type(j.get('totalHits')) is int:return j
                    if r.status in (401,403):raise RuntimeError('Search access denied')
                except Exception:
                    if attempt==2:raise
                await asyncio.sleep(2**attempt)
            raise RuntimeError('Public index request failed')
        r=await ctx.request.get('https://www.setec.mk/api/strapi/category?locale=mk-MK&withSubcategories=true',timeout=30000)
        if not r.ok:raise RuntimeError('Category taxonomy unavailable')
        categories=category_handles(await r.json())
        if not categories:raise RuntimeError('Empty category taxonomy')
        rows={}; missing=set(); seen=set(); handles={}
        async def partition(filters,remaining,leaf=None):
            first=await search(filters)
            total=first['totalHits']
            if total>=CAP:
                if not remaining:
                    # A category can itself exceed the index cap. Split on numeric price,
                    # retaining a separate branch for missing values. Never publish a truncated scan.
                    await split_price(filters,0,100000001)
                    return
                mid=max(1,len(remaining)//2)
                group,rest=remaining[:mid],remaining[mid:]
                expr='product_categories.handle IN '+json.dumps(group,ensure_ascii=False)
                # Positive branch must keep its own categories available for subdivision.
                # Negative branch excludes the group and retains the remaining categories.
                if len(group)==1:
                    await partition(filters+['('+expr+')'],[], group[0])
                else:
                    await partition(filters+['('+expr+')'],group)
                await partition(filters+['NOT ('+expr+')'],rest)
                return
            hits=list(first['hits'])
            for n in range(2,(total+PAGE-1)//PAGE+1):
                nxt=await search(filters,n)
                if nxt['totalHits']!=total:raise RuntimeError('Catalog changed during pagination; retry next run')
                hits.extend(nxt['hits'])
            if len(hits)!=total:raise RuntimeError('Incomplete search partition')
            for h in hits:
                code=str(h.get('external_id') or '')
                if not re.fullmatch(r'\d{1,20}',code):raise RuntimeError('Invalid SKU in published catalog')
                if code in seen:raise RuntimeError('Duplicate SKU: incomplete or unstable pagination')
                seen.add(code)
                n=price(h)
                if n is None:missing.add(code);continue
                rows[code]=int(n);handles[code]=h.get('handle')
        async def split_price(filters,lo,hi):
            field='variants.calculated_price.calculated_amount'
            # Price fields may not be filterable on the public index. Fail closed if rejected.
            first=await search(filters)
            if first['totalHits']<CAP:
                await partition(filters,[])
                return
            if hi-lo<=1:
                raise RuntimeError('An indivisible price partition exceeds the public index cap')
            mid=(lo+hi)//2
            expr=field+' < '+str(mid)
            # NOT retains missing values in the opposite branch.
            await split_price(filters+['('+expr+')'],lo,mid)
            await split_price(filters+['NOT ('+expr+')'],mid,hi)
        await partition([],categories)
        if not rows:raise RuntimeError('No confirmed positive prices')
        # Verify the indexed price against explicitly labelled club prices on a distributed sample.
        codes=sorted(rows)
        for code in [codes[i*(len(codes)-1)//max(1,min(15,len(codes))-1)] for i in range(min(15,len(codes)))]:
            handle=handles[code]
            if not isinstance(handle,str) or not handle:raise RuntimeError('Cannot validate price source')
            await asyncio.sleep(.5)
            resp=await ctx.request.get('https://www.setec.mk/api/medusa/products-with-details-web',params={'handle':handle},timeout=25000)
            if not resp.ok:raise RuntimeError('Club-price validation request failed')
            p=(await resp.json()).get('product') or {}
            if str(p.get('external_id'))!=code or club(p)!=rows[code]:
                raise RuntimeError('Indexed amount does not match explicit club price; refusing publication')
        await browser.close()
        return rows,len(seen),len(missing)

def update(rows,total,missing):
    DATA.mkdir(exist_ok=True)
    previous={}
    manifest=DATA/'manifest.json'
    if manifest.exists():
        previous=json.loads(manifest.read_text())
        if total<previous['catalogCount']*.8:raise RuntimeError('Unexpected catalog coverage drop')
    stamp=int(datetime.datetime.now(datetime.timezone.utc).timestamp()*1000)
    groups=collections.defaultdict(dict)
    for code,p in rows.items():groups[shard(code)][code]=p
    history_count=0
    for key in sorted(set(groups)|{p.stem for p in DATA.glob('[0-9][0-9].json')}):
        path=DATA/(key+'.json')
        history=json.loads(path.read_text()) if path.exists() else {}
        for code,p in groups[key].items():
            points=history.setdefault(code,[])
            if not points or points[-1][1]!=p:points.append([stamp,p])
        history_count+=len(history)
        dump(path,history)
    dump(manifest,{'schema':1,'updatedAt':stamp,'catalogCount':total,'pricedCount':len(rows),'missingPriceCount':missing,'historyCount':history_count,'priceType':'indexed_amount_sample_validated_against_club','status':'complete_index_scan'})
    print('Catalog:',total,'priced:',len(rows),'unpriced:',missing,'historical SKUs:',history_count,flush=True)
if __name__=='__main__':
    update(*asyncio.run(collect()))
