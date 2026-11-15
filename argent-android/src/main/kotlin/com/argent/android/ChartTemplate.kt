package com.argent.android

/**
 * Page for the Lightweight Charts WebView. Kept in its own file because it is large.
 * NOTE: this is a Kotlin raw string, so the JavaScript must never contain a dollar sign.
 */
internal const val CHART_TEMPLATE = """
<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
:root{--bg:#10151c;--text:#9aa6b5;--grid:#202833;--gold:#dfb82f;--up:#10c98b;--down:#ff5269;--strong:#e5e8ed}
html,body{margin:0;padding:0;width:100%;height:100%;background:var(--bg);color:var(--text);font:12px -apple-system,Roboto,sans-serif;overflow:hidden;-webkit-tap-highlight-color:transparent}
#app{display:flex;flex-direction:column;width:100%;height:100%}
#tools{flex:none;height:30px;display:flex;gap:5px;align-items:center;padding:0 6px;white-space:nowrap;overflow-x:auto;overflow-y:hidden}
button{border:1px solid var(--grid);border-radius:5px;background:transparent;color:inherit;padding:4px 9px;font-size:11px;flex:none}
button.on{border-color:var(--gold);color:var(--gold)}
#charts{flex:1 1 auto;min-height:0;position:relative;overflow:hidden}
#chart,#macdChart{width:100%;position:relative;overflow:hidden}
#macdChart{display:none}
#legend{position:absolute;left:8px;top:3px;z-index:5;pointer-events:none;font-size:11px;line-height:1.35;white-space:nowrap;color:var(--text)}
#legend b{font-weight:600;color:var(--strong)}
.up{color:var(--up)}.down{color:var(--down)}
#credit{flex:none;height:16px;line-height:16px;padding:0 8px;font-size:9px;text-align:right;white-space:nowrap;overflow:hidden}
a{color:var(--gold);text-decoration:none}
body.compact #tools{display:none}
</style><script>__LIBRARY__</script></head>
<body>
<div id="app">
<div id="tools"><button id="type">Mum</button><button id="ema" class="on">EMA</button><button id="boll">Bollinger</button><button id="vwap">VWAP</button><button id="macdToggle">MACD</button></div>
<div id="charts"><div id="legend"></div><div id="chart"></div><div id="macdChart"></div></div>
<div id="credit">TradingView Lightweight Charts™ · <a href="https://www.tradingview.com/">TradingView</a></div>
</div>
<script>
var colors={bg:'#10151c',text:'#9aa6b5',grid:'#202833',gold:'#dfb82f',up:'#10c98b',down:'#ff5269',strong:'#e5e8ed'};
var lang='tr',compact=false;
var tz=-new Date().getTimezoneOffset()*60;
var BUCKETS=[1,2,5,10,15,30,60,120,300,600,900,1800,3600,14400,86400];
var MAX_CANDLES=150,VISIBLE_BARS=70;
var chartEl=document.getElementById('chart'),macdEl=document.getElementById('macdChart'),chartsEl=document.getElementById('charts'),legendEl=document.getElementById('legend');
var chart=null,macdChart=null,candleSeries,lineSeries,volSeries,ema12,ema26,upper,lower,macd,signal,histogram,vwapLine=null;
var ticks=[],candles=[],candleMap={},trades=[],volByTime={},bucket=0,vwapValue=null,prec=2;
var active={ema:true,boll:false,vwap:false,macd:false,line:false};
var fitted=false,hovering=false,lastSize='',syncing=false;

function rgba(hex,a){var n=parseInt(hex.slice(1),16);return 'rgba('+((n>>16)&255)+','+((n>>8)&255)+','+(n&255)+','+a+')'}
function baseOptions(width,height){
 return{width:width,height:height,autoSize:false,
  layout:{background:{type:'solid',color:colors.bg},textColor:colors.text,fontSize:11,attributionLogo:false},
  grid:{vertLines:{color:colors.grid},horzLines:{color:colors.grid}},
  crosshair:{mode:0},
  rightPriceScale:{borderColor:colors.grid,scaleMargins:{top:0.12,bottom:0.08}},
  handleScroll:{mouseWheel:false,pressedMouseMove:true,horzTouchDrag:true,vertTouchDrag:false},
  handleScale:{mouseWheel:false,pinch:true,axisPressedMouseMove:true,axisDoubleClickReset:true},
  timeScale:{visible:true,borderColor:colors.grid,timeVisible:true,secondsVisible:false,rightOffset:3,fixLeftEdge:false,fixRightEdge:false}};
}
function availWidth(){return chartsEl.clientWidth||document.documentElement.clientWidth||window.innerWidth||320}
function availHeight(){return chartsEl.clientHeight||Math.max((window.innerHeight||200)-50,100)}
function lineOpts(color,width){return{color:color,lineWidth:width,visible:false,lastValueVisible:false,priceLineVisible:false,crosshairMarkerVisible:false}}
function build(){
 chart=LightweightCharts.createChart(chartEl,baseOptions(availWidth(),availHeight()));
 macdChart=LightweightCharts.createChart(macdEl,baseOptions(availWidth(),60));
 candleSeries=chart.addSeries(LightweightCharts.CandlestickSeries,{upColor:colors.up,downColor:colors.down,borderVisible:false,wickUpColor:colors.up,wickDownColor:colors.down});
 lineSeries=chart.addSeries(LightweightCharts.LineSeries,{color:colors.gold,lineWidth:2,visible:false,lastValueVisible:true,priceLineVisible:true});
 volSeries=chart.addSeries(LightweightCharts.HistogramSeries,{priceFormat:{type:'volume'},priceScaleId:'vol',lastValueVisible:false,priceLineVisible:false});
 chart.priceScale('vol').applyOptions({scaleMargins:{top:0.82,bottom:0}});
 chart.priceScale('right').applyOptions({scaleMargins:{top:0.1,bottom:0.22}});
 ema12=chart.addSeries(LightweightCharts.LineSeries,lineOpts('#e0b82f',1));
 ema26=chart.addSeries(LightweightCharts.LineSeries,lineOpts('#4795ff',1));
 upper=chart.addSeries(LightweightCharts.LineSeries,lineOpts('#ba85ff',1));
 lower=chart.addSeries(LightweightCharts.LineSeries,lineOpts('#ba85ff',1));
 macd=macdChart.addSeries(LightweightCharts.LineSeries,{color:'#10c98b',lineWidth:2,lastValueVisible:false,priceLineVisible:false});
 signal=macdChart.addSeries(LightweightCharts.LineSeries,{color:'#4795ff',lineWidth:1,lastValueVisible:false,priceLineVisible:false});
 histogram=macdChart.addSeries(LightweightCharts.HistogramSeries,{lastValueVisible:false,priceLineVisible:false});
 chart.timeScale().subscribeVisibleLogicalRangeChange(function(r){if(!r||!active.macd||syncing)return;syncing=true;try{macdChart.timeScale().setVisibleLogicalRange(r)}catch(e){}syncing=false});
 macdChart.timeScale().subscribeVisibleLogicalRangeChange(function(r){if(!r||!active.macd||syncing)return;syncing=true;try{chart.timeScale().setVisibleLogicalRange(r)}catch(e){}syncing=false});
 chart.subscribeCrosshairMove(function(p){
  var c=null;
  if(p&&p.time!==undefined){hovering=true;c=candleMap[p.time]||null}else{hovering=false}
  showLegend(c||candles[candles.length-1]);
 });
 applyVisibility();
}

/* ---------- number formatting ---------- */
function precisionFor(v){var a=Math.abs(v);return a>=100?2:(a>=1?3:(a>=0.01?5:8))}
function fmt(v){return (v===null||v===undefined||!isFinite(v))?'-':v.toFixed(prec)}
function fmtVol(v){if(!v)return '0';if(v>=1e9)return (v/1e9).toFixed(2)+'B';if(v>=1e6)return (v/1e6).toFixed(2)+'M';if(v>=1e3)return (v/1e3).toFixed(2)+'K';return v>=100?v.toFixed(0):v.toFixed(2)}
function showLegend(c){
 if(!c){legendEl.innerHTML='';return}
 var cls=c.close>=c.open?'up':'down';
 var chg=c.open?((c.close-c.open)/c.open*100):0;
 var v=volByTime[c.time]||0;
 var L=lang==='en'?['O','H','L','C','Vol']:['A','Y','D','K','Hac'];
 var s='<span class="'+cls+'">';
 if(!compact)s+=L[0]+' <b class="'+cls+'">'+fmt(c.open)+'</b> '+L[1]+' <b class="'+cls+'">'+fmt(c.high)+'</b> '+L[2]+' <b class="'+cls+'">'+fmt(c.low)+'</b> ';
 s+=L[3]+' <b class="'+cls+'">'+fmt(c.close)+'</b> '+(chg>=0?'+':'')+chg.toFixed(2)+'%</span>';
 s+=' <span class="'+cls+'">'+L[4]+' <b class="'+cls+'">'+fmtVol(v)+'</b></span>';
 legendEl.innerHTML=s;
}

/* ---------- candles from ticks ---------- */
function bucketOf(tMs){return Math.floor((Math.floor(tMs/1000)+tz)/bucket)*bucket}
function chooseBucket(){
 if(!ticks.length)return;
 var span=(ticks[ticks.length-1].t-ticks[0].t)/1000,target=compact?50:VISIBLE_BARS;
 bucket=BUCKETS[BUCKETS.length-1];
 for(var i=0;i<BUCKETS.length;i++){if(span/BUCKETS[i]<=target){bucket=BUCKETS[i];break}}
}
function addToCandles(t,p){
 var ts=bucketOf(t),last=candles[candles.length-1];
 if(last&&ts<last.time)return;
 if(last&&ts===last.time){if(p>last.high)last.high=p;if(p<last.low)last.low=p;last.close=p;return}
 var o=last?last.close:p,c={time:ts,open:o,high:Math.max(o,p),low:Math.min(o,p),close:p};
 candles.push(c);candleMap[ts]=c;
}
function rebuildCandles(){
 candles=[];candleMap={};
 for(var i=0;i<ticks.length;i++)addToCandles(ticks[i].t,ticks[i].p);
 rebuildVolume();
}
function rebuildVolume(){
 volByTime={};
 if(!candles.length)return;
 var first=candles[0].time;
 for(var i=0;i<trades.length;i++){var ts=bucketOf(trades[i].t);if(ts>=first)volByTime[ts]=(volByTime[ts]||0)+trades[i].q}
}
function volumeData(){
 var up=rgba(colors.up,0.55),down=rgba(colors.down,0.55);
 return candles.map(function(c){return{time:c.time,value:volByTime[c.time]||0,color:c.close>=c.open?up:down}});
}
function ema(values,period){if(!values.length)return [];var k=2/(period+1),out=[values[0]];for(var i=1;i<values.length;i++)out.push(values[i]*k+out[i-1]*(1-k));return out}
function lineData(values){return candles.map(function(c,i){return{time:c.time,value:values[i]}})}
function renderIndicators(){
 if(!candles.length)return;
 var closes=candles.map(function(c){return c.close});
 var e12=ema(closes,12),e26=ema(closes,26);
 if(active.ema){ema12.setData(lineData(e12));ema26.setData(lineData(e26))}
 if(active.boll){
  var u=[],l=[];
  for(var i=19;i<closes.length;i++){var sum=0,j;for(j=i-19;j<=i;j++)sum+=closes[j];var mean=sum/20,vr=0;for(j=i-19;j<=i;j++)vr+=Math.pow(closes[j]-mean,2);var d=Math.sqrt(vr/20);u.push({time:candles[i].time,value:mean+2*d});l.push({time:candles[i].time,value:mean-2*d})}
  upper.setData(u);lower.setData(l);
 }
 if(active.macd){
  var mv=closes.map(function(_,i){return e12[i]-e26[i]}),sv=ema(mv,9);
  macd.setData(lineData(mv));signal.setData(lineData(sv));
  histogram.setData(candles.map(function(c,i){return{time:c.time,value:mv[i]-sv[i],color:mv[i]>=sv[i]?rgba(colors.up,0.7):rgba(colors.down,0.7)}}));
 }
}
function applyVwap(){
 if(!candleSeries)return;
 if(vwapLine){try{candleSeries.removePriceLine(vwapLine)}catch(e){}vwapLine=null}
 if(active.vwap&&vwapValue!==null)vwapLine=candleSeries.createPriceLine({price:vwapValue,color:colors.down,lineWidth:1,lineStyle:LightweightCharts.LineStyle.Dashed,axisLabelVisible:true,title:'VWAP'});
}
function applyVisibility(){
 candleSeries.applyOptions({visible:!active.line});
 lineSeries.applyOptions({visible:active.line});
 ema12.applyOptions({visible:active.ema});ema26.applyOptions({visible:active.ema});
 upper.applyOptions({visible:active.boll});lower.applyOptions({visible:active.boll});
}
function renderAll(fit){
 if(!chart||!candles.length)return;
 prec=precisionFor(candles[candles.length-1].close);
 var pf={type:'price',precision:prec,minMove:Math.pow(10,-prec)};
 candleSeries.applyOptions({priceFormat:pf});lineSeries.applyOptions({priceFormat:pf});
 chart.applyOptions({timeScale:{secondsVisible:bucket<60}});
 candleSeries.setData(candles);
 lineSeries.setData(candles.map(function(c){return{time:c.time,value:c.close}}));
 volSeries.setData(volumeData());
 renderIndicators();applyVwap();
 if(fit||!fitted){var n=candles.length;chart.timeScale().setVisibleLogicalRange({from:n-VISIBLE_BARS,to:n+3});fitted=true}
 if(!hovering)showLegend(candles[candles.length-1]);
 notify();
}
function notify(){try{if(window.ArgentBridge)window.ArgentBridge.rendered(candles.length)}catch(e){}}

/* ---------- API called from the app ---------- */
function setTicks(arr){
 ticks=[];
 for(var i=0;i<arr.length;i++){var t=arr[i][0],p=arr[i][1];if(isFinite(t)&&isFinite(p)&&(!ticks.length||t>ticks[ticks.length-1].t))ticks.push({t:t,p:p})}
 if(ticks.length>2000)ticks=ticks.slice(-2000);
 chooseBucket();rebuildCandles();renderAll(true);
}
function pushTicks(arr){
 if(!ticks.length){setTicks(arr);return}
 var from=Math.max(candles.length-1,0),changed=false,rebucket=false;
 for(var i=0;i<arr.length;i++){
  var t=arr[i][0],p=arr[i][1];
  if(!isFinite(t)||!isFinite(p)||t<=ticks[ticks.length-1].t)continue;
  ticks.push({t:t,p:p});addToCandles(t,p);changed=true;
  if(candles.length>MAX_CANDLES){rebucket=true;break}
 }
 if(ticks.length>2000)ticks=ticks.slice(-2000);
 if(!changed)return;
 if(rebucket){
  var idx=BUCKETS.indexOf(bucket);bucket=BUCKETS[Math.min(idx+1,BUCKETS.length-1)];
  /* keep any ticks that arrived in this batch after the break */
  for(var k=0;k<arr.length;k++){var tk=arr[k][0];if(isFinite(tk)&&tk>ticks[ticks.length-1].t&&isFinite(arr[k][1]))ticks.push({t:tk,p:arr[k][1]})}
  rebuildCandles();renderAll(true);return;
 }
 try{
  var vol=volumeData();
  for(var j=from;j<candles.length;j++){
   candleSeries.update(candles[j]);
   lineSeries.update({time:candles[j].time,value:candles[j].close});
   volSeries.update(vol[j]);
  }
  renderIndicators();
 }catch(e){console.warn('argent chart update: '+e);renderAll(false)}
 if(!hovering)showLegend(candles[candles.length-1]);
 notify();
}
function setTrades(arr){
 trades=[];
 for(var i=0;i<arr.length;i++){if(isFinite(arr[i][0])&&isFinite(arr[i][1]))trades.push({t:arr[i][0],q:arr[i][1]})}
 rebuildVolume();
 if(chart&&candles.length){try{volSeries.setData(volumeData())}catch(e){console.warn('argent volume: '+e)}if(!hovering)showLegend(candles[candles.length-1])}
}
function resetAll(){
 ticks=[];candles=[];candleMap={};trades=[];volByTime={};bucket=0;fitted=false;hovering=false;vwapValue=null;
 legendEl.innerHTML='';
 notify();
 if(!chart)return;
 [candleSeries,lineSeries,volSeries,ema12,ema26,upper,lower,macd,signal,histogram].forEach(function(s){try{s.setData([])}catch(e){}});
 applyVwap();
}
function applyTheme(){
 var r=document.documentElement.style;
 r.setProperty('--bg',colors.bg);r.setProperty('--text',colors.text);r.setProperty('--grid',colors.grid);r.setProperty('--gold',colors.gold);r.setProperty('--up',colors.up);r.setProperty('--down',colors.down);r.setProperty('--strong',colors.strong);
 if(!chart)return;
 [chart,macdChart].forEach(function(c){c.applyOptions({layout:{background:{type:'solid',color:colors.bg},textColor:colors.text},grid:{vertLines:{color:colors.grid},horzLines:{color:colors.grid}},rightPriceScale:{borderColor:colors.grid},timeScale:{borderColor:colors.grid}})});
 candleSeries.applyOptions({upColor:colors.up,downColor:colors.down,wickUpColor:colors.up,wickDownColor:colors.down});
 lineSeries.applyOptions({color:colors.gold});
 ema12.applyOptions({color:colors.gold});
 if(candles.length){volSeries.setData(volumeData());renderIndicators()}
 applyVwap();
}
window.argentReset=function(){try{resetAll()}catch(e){console.warn('argent reset: '+e)}};
window.argentSetTicks=function(a){try{setTicks(a)}catch(e){console.error('argent chart: '+e)}};
window.argentTicks=function(a){try{pushTicks(a)}catch(e){console.warn('argent chart: '+e)}};
window.argentSetTrades=function(a){try{setTrades(a)}catch(e){console.warn('argent trades: '+e)}};
window.argentSetVwap=function(v){vwapValue=(v!==null&&isFinite(v))?v:null;try{applyVwap()}catch(e){}};
window.argentSetTheme=function(bg,text,grid,gold,up,down,strong){
 if(colors.bg===bg&&colors.text===text&&colors.grid===grid&&colors.gold===gold&&colors.up===up&&colors.down===down&&colors.strong===strong)return;
 colors={bg:bg,text:text,grid:grid,gold:gold,up:up,down:down,strong:strong};
 try{applyTheme()}catch(e){console.warn('argent theme: '+e)}
};
function setTypeLabel(){document.getElementById('type').textContent=active.line?(lang==='en'?'Line':'Çizgi'):(lang==='en'?'Candles':'Mum')}
window.argentSetMode=function(c,l){compact=!!c;lang=l==='en'?'en':'tr';document.body.classList.toggle('compact',compact);setTypeLabel();layout(true);if(candles.length&&!hovering)showLegend(candles[candles.length-1])};
window.argentRelayout=function(){layout(true)};
window.argentCanvasSize=function(){var c=chartEl.querySelector('canvas');return c?Math.min(c.clientWidth,c.clientHeight):0};

/* Sizes are applied explicitly so no WebView build has to resolve flex sizes on its own. */
function layout(force){
 if(!chart)return;
 var w=availWidth(),total=availHeight();
 var mainH=total,macdH=0;
 if(active.macd){macdH=Math.max(Math.floor(total*0.3),56);mainH=Math.max(total-macdH,60)}
 var key=w+'x'+total+'/'+(active.macd?1:0);
 if(!force&&key===lastSize)return;
 lastSize=key;
 macdEl.style.display=active.macd?'block':'none';
 chartEl.style.height=mainH+'px';macdEl.style.height=macdH+'px';
 chart.resize(w,mainH);
 if(active.macd)macdChart.resize(w,macdH);
 chart.applyOptions({timeScale:{visible:!active.macd}});
}
function wire(id,key){document.getElementById(id).onclick=function(){
 active[key]=!active[key];document.getElementById(id).classList.toggle('on',active[key]);
 if(key==='macd')layout(true);
 try{applyVisibility();renderIndicators();applyVwap()}catch(e){console.warn('argent toggle: '+e)}
}}
wire('ema','ema');wire('boll','boll');wire('vwap','vwap');wire('macdToggle','macd');
document.getElementById('type').onclick=function(){active.line=!active.line;setTypeLabel();applyVisibility()};
try{build();layout(true)}catch(e){console.error('argent chart init: '+e)}
window.addEventListener('resize',function(){layout(false)});
if(window.ResizeObserver){try{new ResizeObserver(function(){layout(false)}).observe(chartsEl)}catch(e){}}
</script></body></html>
"""
