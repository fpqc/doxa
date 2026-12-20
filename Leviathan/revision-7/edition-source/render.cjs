const {chromium}=require('C:/Users/fpqc/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const {pathToFileURL}=require('url'),path=require('path'),fs=require('fs');
(async()=>{
const dir=path.resolve('../../../build/leviathan7/proof');
for(const exe of ['C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe','C:/Program Files/Google/Chrome/Application/chrome.exe']){
if(!fs.existsSync(exe))continue;
const browser=await chromium.launch({executablePath:exe,headless:true});
try{
const p=await browser.newPage();console.log(exe,browser.version())
for(const width of [320,390,960]){
await p.setViewportSize({width,height:760});let issues=[];
for(const f of fs.readdirSync(dir).filter(f=>f.endsWith('.xhtml'))){
await p.goto(pathToFileURL(path.join(dir,f)).href);
await p.evaluate(()=>document.fonts.ready);
let bad=await p.evaluate(()=>[...document.querySelectorAll("h1,h2,h3")].filter(h=>!document.body.classList.contains("end")&&(!getComputedStyle(h).fontFamily.includes("Cormorant")|| !document.fonts.check('600 16px "Cormorant SC"'))).length + [...document.images].filter(i=>!i.naturalWidth).length);
if(f==="end.xhtml" && await p.locator('a[href="https://github.com/fpqc/doxa"]:visible').count()!==3)issues.push([f,"GitHub"]);
if(f==="ch38.xhtml"){await p.locator("#isaiah-ref").click();await p.waitForURL("**#isaiah");await p.locator("#isaiah a").click();await p.waitForURL("**#isaiah-ref");console.log("Isaiah",width)}
if(f==="end.xhtml"||f==="flyleaf.xhtml"){
 const v=await p.evaluate(()=>{let r=document.images[0].getBoundingClientRect();return [r.x,r.y,r.width,r.bottom,document.documentElement.scrollHeight]});
 console.log(f,width,v);
 if(v[4]>760|| (f==="end.xhtml"&& (Math.abs(v[0]+v[2]/2-width/2)>2||v[2]<=199)))issues.push([f,v]);
}
if(await p.evaluate(()=>[...document.querySelectorAll("h2.summary")].some(h=>getComputedStyle(h).textTransform!=="uppercase" || [...h.querySelectorAll(".capital")].some(s=>parseFloat(getComputedStyle(s).fontSize)<=parseFloat(getComputedStyle(h).fontSize)))))issues.push([f,"caps"]);
if(bad)issues.push([f,"font or image",bad]);
if(width===390&&["flyleaf.xhtml","title.xhtml","ch01.xhtml","end.xhtml","ch33.xhtml","ch29.xhtml","ch46.xhtml","ch47.xhtml","frontispiece.xhtml"].includes(f))await p.screenshot({path:f+".png"});
let x=await p.evaluate(()=>[document.documentElement.scrollWidth,document.querySelectorAll('parsererror').length,document.querySelectorAll('q').length,document.querySelector('q')&&getComputedStyle(document.querySelector('q')).quotes]);
if(x[0]>width+1||x[1]||x[2]&&!x[3].includes('“'))issues.push([f,x]);
if(f==='ch20.xhtml'){await p.locator('#ref3915').click();await p.waitForURL('**/#note3915'.replace('/#','#'));await p.locator('#note3915 a').click();await p.waitForURL('**#ref3915');console.log('Round trip',width)}
if(width===390&&['ch20.xhtml','ch42.xhtml'].includes(f)){
await p.evaluate(()=>document.querySelector(location.pathname.endsWith('ch20.xhtml')?'#note3915':'[lang=grc]')?.scrollIntoView({block:'center'}))
await p.screenshot({path:f+'.png'})
}}
console.log(width,JSON.stringify(issues));
if(issues.length)process.exitCode=1;} }finally{await browser.close()} break; } })()
