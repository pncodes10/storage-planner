// The app's own Tesseract build (app/src/main/assets/ocr, simd core + eng.traineddata) run directly in Node, same calls as
// its worker: Init(eng, LSTM), default page mode, SetImageFile, Recognize, GetJSONText -> words with confidence.
const fs=require('fs'),path=require('path'); const [,,A,W,mod,k,edge]=process.argv;
(async()=>{
 const M=await require(path.join(A,'tesseract-core-simd-lstm.wasm.js'))({print(){},printErr(){}});
 M.FS.writeFile('./eng.traineddata',fs.readFileSync(path.join(A,'eng.traineddata')));
 const api=new M.TessBaseAPI(); if(api.Init(null,'eng',1)===-1) throw Error('init');
 const l=fs.readdirSync(W).filter(f=>f.endsWith('.'+edge+'.jpg')).sort().filter((_,i)=>i%mod==k);
 for(const f of l){ const out=path.join(W,f.replace('.'+edge+'.jpg',edge=='1600'?'.ocr.json':'.ocr360.json')); if(fs.existsSync(out)) continue;
  M.FS.writeFile('/input',new Uint8Array(fs.readFileSync(path.join(W,f)))); let words=[];
  if(api.SetImageFile(1,0)!==1){ api.Recognize(null); const j=JSON.parse(api.GetJSONText());
   for(const b of j.blocks||[]) for(const p of b.paragraphs) for(const l of p.lines) for(const w of l.words) words.push([w.text,Math.round(w.confidence)]); }
  fs.writeFileSync(out,JSON.stringify(words)); }
})().catch(e=>{console.error(e);process.exit(1)});
