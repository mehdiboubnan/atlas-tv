#!/usr/bin/env python3
"""Synthetic provider fixtures: no actual IPTV credentials or subscription needed."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from datetime import datetime, timezone, timedelta
from pathlib import Path
import json, urllib.parse, gzip, time, threading
class Fixture(BaseHTTPRequestHandler):
 failures=set()
 catalogue_requests={}
 catalogue_lock=threading.Lock()
 def do_GET(self):
  url=urllib.parse.urlparse(self.path); query=urllib.parse.parse_qs(url.query)
  if url.path=='/flaky.m3u':
   key=query.get('case',['default'])[0]
   if key not in self.failures:
    self.failures.add(key);self.send_error(503);return
   self.reply(b'#EXTM3U\n#EXTINF:-1 group-title="Recovered",Recovered Channel\nhttps://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8\n','audio/x-mpegurl')
  elif url.path=='/slow.m3u':
   time.sleep(min(30,max(0,float(query.get('delay',['4'])[0]))))
   self.reply(b'#EXTM3U\n#EXTINF:-1 group-title="Slow import",Slow Channel\nhttps://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8\n','audio/x-mpegurl')
  elif url.path=='/long.m3u':
   name='International cinema and documentaries with news, sport and music from around the world'
   self.reply(('#EXTM3U\n#EXTINF:-1 group-title="'+name+'",Long Group Channel\nhttps://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8\n#EXTINF:-1 group-title="News",News Channel\nhttps://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8\n').encode(),'audio/x-mpegurl')
  elif url.path=='/playlist.m3u':
   body='#EXTM3U x-tvg-url="http://10.0.2.2:8765/guide.xml.gz"\n'
   for i in range(3):body+=f'#EXTINF:-1 tvg-id="test-{i}" group-title="Cinema",Test Channel {i+1}\nhttps://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8\n'
   self.reply(body.encode(),'audio/x-mpegurl')
  elif url.path=='/news.m3u':
   body='#EXTM3U\n'
   for group in ['News','World']:body+=f'#EXTINF:-1 group-title="{group}",{group} Channel\nhttps://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8\n'
   self.reply(body.encode(),'audio/x-mpegurl')
  elif url.path=='/paging.m3u':
   body='#EXTM3U\n'
   for i in range(1,43):body+=f'#EXTINF:-1 group-title="Paging Group {i:02d}",Paging Channel {i:02d}\nhttp://10.0.2.2:8765/live/{i}.ts\n'
   self.reply(body.encode(),'audio/x-mpegurl')
  elif url.path.startswith('/guide.xml') or url.path=='/xmltv.php':
   now=datetime.now(timezone.utc);a=(now-timedelta(minutes=20)).strftime('%Y%m%d%H%M%S +0000');b=(now+timedelta(minutes=40)).strftime('%Y%m%d%H%M%S +0000')
   xml='<tv>'+''.join(f'<programme start="{a}" stop="{b}" channel="test-{i}"><title>Fixture programme {i}</title><desc>A synthetic programme for testing.</desc></programme>' for i in range(3))+'</tv>'
   self.reply(gzip.compress(xml.encode()) if url.path.endswith('.gz') else xml.encode(),'application/gzip' if url.path.endswith('.gz') else 'application/xml')
  elif url.path in ('/fixture-poster.jpg','/fixture-backdrop.jpg'):
   filename='atlas_bunny.jpg' if url.path.endswith('backdrop.jpg') else 'atlas_coast.jpg'
   poster=Path(__file__).resolve().parents[1]/'app/src/main/res/drawable-nodpi'/filename
   self.reply(poster.read_bytes(),'image/jpeg')
  elif url.path.startswith(('/movie/atlas-test/test-only/','/series/atlas-test/test-only/')):
   self.send_response(302)
   self.send_header('Location','https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8')
   self.end_headers()
  elif url.path.startswith('/cache-fixture/') and url.path.endswith('/player_api.php'):
   self.cache_fixture(url.path,query)
  elif url.path=='/large-catalogue/player_api.php':
   action=query.get('action',[''])[0]
   if action in ('get_vod_streams','get_series'):
    self.large_catalogue('stream_id' if action=='get_vod_streams' else 'series_id')
   else:
    self.reply(b'[{"category_id":"1","category_name":"Large fixture"}]','application/json')
  elif url.path=='/player_api.php':
   if query.get('username')!=['atlas-test'] or query.get('password')!=['test-only']:data={'user_info':{'auth':0}}
   elif query.get('action')==['get_live_categories']:data=[{'category_id':'1','category_name':'Cinema'}]
   elif query.get('action')==['get_live_streams']:data=[{'stream_id':i+1,'name':f'XC Channel {i+1}','category_id':'1','epg_channel_id':f'test-{i}'} for i in range(2)]
   elif query.get('action')==['get_vod_categories']:
    data=[{'category_id':'10','category_name':'Animation'}, {'category_id':'11','category_name':'Documentaries'}]
   elif query.get('action')==['get_vod_streams']:
    data=[{'stream_id':10+i,'name':name,'category_id':group,'container_extension':'m3u8','stream_icon':'http://10.0.2.2:8765/fixture-poster.jpg','backdrop_path':['','http://10.0.2.2:8765/fixture-backdrop.jpg'],'release_date':'2025-04-01','rating':'7.5','plot':'A sample movie used for playback testing.'} for i,(name,group) in enumerate([('Sample Film','10'),('Next Film','10'),('Forest Film','11')])]
   elif query.get('action')==['get_series_categories']:data=[{'category_id':'12','category_name':'Adventure'}]
   elif query.get('action')==['get_series']:
    data=[{'series_id':20,'name':'Sample Show','category_id':'12','cover':'http://10.0.2.2:8765/fixture-poster.jpg','backdrop_path':'http://10.0.2.2:8765/fixture-backdrop.jpg','plot':'Sample episodes for season navigation.'}]
   elif query.get('action')==['get_series_info'] and query.get('series_id')==['20']:
    data={'episodes': {'2':[{'id':31,'episode_num':1,'title':'Second season premiere','container_extension':'m3u8'}], '1':[{'id':30,'episode_num':1,'title':'First season premiere','container_extension':'m3u8'}]}}
   else:data={'user_info':{'auth':1,'status':'Active'}}
   self.reply(json.dumps(data).encode(),'application/json')
  else:self.send_error(404)
 def cache_fixture(self,path,query):
  action=query.get('action',[''])[0]
  if action in ('get_vod_categories','get_series_categories'):
   category='Fixture series' if action=='get_series_categories' else 'Fixture movies'
   self.reply(json.dumps([{'category_id':'1','category_name':category}]).encode(),'application/json')
   return
  if action not in ('get_vod_streams','get_series'):
   self.send_error(404)
   return
  password=query.get('password',[''])[0]
  key=(path,action,password)
  with self.catalogue_lock:
   attempt=self.catalogue_requests.get(key,0)+1
   self.catalogue_requests[key]=attempt
  refresh=path.startswith('/cache-fixture/refresh-')
  if attempt>(2 if refresh else 1):
   self.send_error(503)
   return
  time.sleep(1 if refresh and attempt==2 else .2)
  id_field='stream_id' if action=='get_vod_streams' else 'series_id'
  self.reply(json.dumps([{id_field:1,'name':f'{password} {attempt}','category_id':'1'}]).encode(),'application/json')
 def large_catalogue(self,id_field):
  self.send_response(200)
  self.send_header('Content-Type','application/json')
  self.send_header('Content-Encoding','gzip')
  self.end_headers()
  with gzip.GzipFile(fileobj=self.wfile,mode='wb',compresslevel=1) as stream:
   first={id_field:1,'name':'First title','category_id':'1'}
   last={id_field:2,'name':'Last title','category_id':'1'}
   stream.write(b'['+json.dumps(first).encode()+b',')
   padding=b'{"ignored":"'+b'x'*1_000_000+b'"},'
   for _ in range(51):
    stream.write(padding)
   stream.write(json.dumps(last).encode()+b']')
 def reply(self,body,kind):
  self.send_response(200);self.send_header('Content-Type',kind);self.send_header('Content-Length',str(len(body)));self.end_headers();self.wfile.write(body)
 def log_message(self,*args):pass
if __name__=='__main__':ThreadingHTTPServer(('127.0.0.1',8765),Fixture).serve_forever()
