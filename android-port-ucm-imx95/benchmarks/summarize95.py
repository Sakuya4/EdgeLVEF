import re,statistics,csv,pathlib
s=pathlib.Path('perf95.log').read_text(encoding='utf-8-sig')
rows=[]
for name,k,t,p,h,r in re.findall(r'BoardPerf: (guide|ef) (\d+) ms=([\d.]+).*?pssKB=(\d+).*?VmHWM:\s*(\d+).*?VmRSS:\s*(\d+)',s):
 rows.append([name,int(k),float(t),int(p)/1024,int(h)/1024,int(r)/1024])
with open('imx95-performance.csv','w',newline='') as f:
 w=csv.writer(f);w.writerow(['model','trial_zero_is_warmup','ms','post_call_pss_MiB','process_peak_rss_MiB','post_call_rss_MiB']);w.writerows(rows)
for model,count in [('guide',3),('ef',10)]:
 a=[x for x in rows if x[0]==model and x[1]>0]
 assert len(a)==count,len(a)
 v=[x[2] for x in a]
 print(model, 'mean ms, median, min, max, calls/s, peak RSS MiB, last PSS MiB',statistics.mean(v),statistics.median(v),min(v),max(v),1000/statistics.mean(v),max(x[4] for x in a),a[-1][3])
