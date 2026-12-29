#!/usr/bin/env python3
"""Build separate offline packs from public datasets; no caller queries or API keys.
Python 3.10+, pip install phonenumbers; optional osmium for OSM PBF.
"""
import argparse, csv, collections, datetime as dt, pathlib, re, sys, urllib.request, urllib.parse, tempfile, json
from html.parser import HTMLParser

FTC = 'https://www.ftc.gov/policy-notices/open-government/data-sets/do-not-call-data'
FCC = 'https://opendata.fcc.gov/resource/vakf-fz8e.csv'

def clean(s):
    return ' '.join(str(s or '').split())[:200]

def key(s, region='US'):
    import phonenumbers as pn
    s = str(s or '').strip()
    if not re.fullmatch(r'[+0-9(). -]{7,30}',s): return None
    try:
        n = pn.parse(s,region)
        return pn.format_number(n,pn.PhoneNumberFormat.E164) if pn.is_valid_number(n) else None
    except pn.NumberParseException: return None

def canonical(s): return re.sub(r'[^a-z0-9]','',s.lower())
def field(row,*names):
    return next((row[canonical(n)] for n in names if canonical(n) in row),'')

def date(s):
    s = str(s or '').strip()
    try: return dt.date.fromisoformat(s[:10]).isoformat()
    except ValueError:
        for fmt in ('%m/%d/%Y','%m/%d/%Y %H:%M:%S','%m/%d/%Y %I:%M:%S %p'):
            try: return dt.datetime.strptime(s,fmt).date().isoformat()
            except ValueError: pass
    return ''

def complaint_rows(paths, source):
    counts = collections.defaultdict(lambda: [0,'',0,collections.Counter()])
    for path in paths:
        with open(path,encoding='utf-8-sig',newline='') as f:
            reader=csv.DictReader(f)
            headers={canonical(x) for x in reader.fieldnames or []}
            aliases=('company phone number','company phone','phone number','originating phone number') if source=='FTC' else ('caller id number',)
            if not headers.intersection(map(canonical,aliases)): raise ValueError(f'{path}: caller-number column not found: {reader.fieldnames}')
            for row in reader:
                r={canonical(k):v for k,v in row.items() if k is not None}
                n=key(field(r,*aliases))
                if not n: continue
                a=counts[n]; a[0]+=1
                a[1]=max(a[1],date(field(r,'created date','date created','date received','received date','complaint date','createddate','date')))
                a[2]+=int(source=='FTC' and str(field(r,'recorded message or robocall','robocall')).strip().lower() in ('y','yes','true','1'))
                category=clean(field(r,'subject','issue','phone issue','type of call'))
                if category: a[3][category]+=1
    for n,(count,latest,robo,cats) in sorted(counts.items()):
        yield (n,'',cats.most_common(1)[0][0] if cats else '',count,latest,robo)

class Links(HTMLParser):
    def __init__(self): super().__init__(); self.urls=[]
    def handle_starttag(self,tag,attrs):
        if tag=='a':
            url=urllib.parse.urljoin(FTC,dict(attrs).get('href',''))
            p=urllib.parse.urlparse(url)
            if p.scheme=='https' and p.hostname=='www.ftc.gov' and re.search(r'DNC_Complaint_Numbers_\d{4}-\d{2}-\d{2}\.csv$',p.path,re.I): self.urls.append(url)

def download(url,path):
    req=urllib.request.Request(url,headers={'User-Agent':'RelayLink public dataset builder/0.5 (manual download)'})
    with urllib.request.urlopen(req,timeout=90) as src,open(path,'wb') as dst:
        total=0
        while chunk:=src.read(65536):
            total+=len(chunk)
            if total>250*1024*1024: raise ValueError('Download exceeds 250 MB limit; use smaller regional/date extract')
            dst.write(chunk)

def ftc_fetch(root, days):
    req=urllib.request.Request(FTC,headers={'User-Agent':'RelayLink public dataset builder/0.5'})
    with urllib.request.urlopen(req,timeout=60) as response: html=response.read(4*1024*1024).decode('utf-8','replace')
    parser=Links();parser.feed(html)
    urls=sorted(set(parser.urls),reverse=True)[:days]
    if not urls: raise ValueError('No FTC daily CSV links found; download manually and use ftc mode')
    files=[]
    for url in urls:
        path=root/pathlib.PurePosixPath(urllib.parse.urlparse(url).path).name
        print('Downloading',path.name,file=sys.stderr);download(url,path);files.append(path)
    return files, f'FTC daily file releases {files[-1].stem[-10:]} to {files[0].stem[-10:]} ({len(files)} files)'

def fcc_fetch(root, days):
    start=(dt.date.today()-dt.timedelta(days=days)).isoformat()
    # Fixed bulk date-range query; never includes any user's number.
    with urllib.request.urlopen('https://opendata.fcc.gov/api/views/vakf-fz8e.json',timeout=60) as response:
        cols=json.load(response)['columns']
    names={canonical(c['name']):c['fieldName'] for c in cols if 'name' in c and 'fieldName' in c}
    date_col=next((names[n] for n in ('datereceived','receiveddate','datecreated','createddate','complaintdate','date') if n in names),None)
    if not date_col or not re.fullmatch(r'[a-zA-Z_][a-zA-Z_0-9]*',date_col): raise ValueError('FCC date field not found; export CSV manually')
    query={'$select':f'caller_id_number,{date_col} as date_received,issue', '$where':f"{date_col} >= '{start}T00:00:00' AND caller_id_number IS NOT NULL", '$order':f'{date_col} DESC,:id', '$limit':50000}
    # Page with deterministic order; avoid unbounded downloads.
    files=[]
    for offset in range(0,500000,50000):
        query['$offset']=offset
        path=root/f'fcc-{offset}.csv'; download(FCC+'?'+urllib.parse.urlencode(query),path)
        with open(path,encoding='utf-8-sig',newline='') as f: count=sum(1 for _ in csv.DictReader(f))
        if count: files.append(path)
        if count<50000: return files,f'FCC records received since {start} (download {dt.date.today()})'
    raise ValueError('FCC download reached row cap; choose fewer days')

def osm_rows(path,region):
    import osmium
    entries=set()
    class Handler(osmium.SimpleHandler):
        def capture(self,obj):
            t=obj.tags; name=clean(t.get('name'))
            # Named public-facing organizations only; avoid residential/private listing records.
            category=next((f'{k}: {t.get(k)}' for k in ('shop','amenity','office','healthcare','tourism','craft','leisure') if t.get(k)), '')
            if not name or not category or t.get('access')=='private': return
            for tag in ('phone','contact:phone'):
                for raw in (t.get(tag) or '').split(';'):
                    n=key(raw,region)
                    if n: entries.add((n,name,clean(category),0,'',0))
        def node(self,o): self.capture(o)
        def way(self,o): self.capture(o)
        def relation(self,o): self.capture(o)
    Handler().apply_file(str(path))
    yield from sorted(entries)

def write_pack(out,source,coverage,rows,max_mib):
    tmp=out.with_suffix(out.suffix+'.tmp'); count=0
    try:
        with tmp.open('w',encoding='utf-8',newline='\n') as f:
            f.write('CALLERLENS-PACK-1\t'+source+'\t'+clean(coverage)+'\n')
            for row in rows:
                f.write('\t'.join(map(str,row))+'\n');count+=1
                if count>1_000_000 or f.tell()>max_mib*1024*1024: raise ValueError('Pack too large; select smaller date range or region')
        if not count: raise ValueError('No valid records; no pack written')
        tmp.replace(out);print(f'{out}: {count:,} records')
    finally:
        if tmp.exists(): tmp.unlink()

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('source',choices=['ftc','fcc','ftc-download','fcc-download','osm']);p.add_argument('inputs',nargs='*',type=pathlib.Path);p.add_argument('--out',required=True,type=pathlib.Path);p.add_argument('--coverage');p.add_argument('--region',default='US');p.add_argument('--days',type=int,default=30);p.add_argument('--max-mib',type=int,choices=[10,25,50,100],default=25);a=p.parse_args()
    if not 1<=a.days<=365: p.error('--days must be 1–365')
    with tempfile.TemporaryDirectory() as d:
        source=a.source.split('-')[0].upper();paths=a.inputs;coverage=a.coverage
        if a.source=='ftc-download': paths,coverage=ftc_fetch(pathlib.Path(d),a.days)
        if a.source=='fcc-download': paths,coverage=fcc_fetch(pathlib.Path(d),a.days)
        if not paths: p.error('No input files')
        if len(set(map(lambda x:x.resolve(),paths)))!=len(paths): p.error('Repeated input file')
        if not coverage: p.error('Supply --coverage describing extract/date range')
        if source=='OSM' and len(paths)!=1: p.error('Supply one regional .osm.pbf extract')
        rows=osm_rows(paths[0],a.region) if source=='OSM' else complaint_rows(paths,source)
        write_pack(a.out,source,coverage,rows,a.max_mib)

if __name__=='__main__': main()
