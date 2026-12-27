const fs=require('fs'),vm=require('vm'),crypto=require('crypto'),assert=require('assert');
const props={},cache={},rows=[],mails=[];let geminiMode='chat';const calls=[];
function unq(v){v=String(v);return v.startsWith("'")?v.slice(1):v}
const mk=data=>({setFrozenRows(){},getMaxRows:()=>1000,getLastRow:()=>data.length,
 appendRow(r){data.push(r.map(unq))},deleteRow(n){data.splice(n-1,1)},getDataRange:()=>({getValues:()=>data}),
 getRange:(row)=>({setNumberFormat(){},setValues(v){data[row-1]=v[0].map(unq)}})});
const sheets={Users:mk(rows)},reports=[],devices=[],fraud=[],videos=[];let searches=0;
const ss={getSheetByName:n=>sheets[n]||null,insertSheet:n=>(sheets[n]=mk(n==='Reports'?reports:n==='Devices'?devices:n==='Fraud'?fraud:n==='Videos'?videos:rows)),getId:()=>'sid'};
const signed=b=>[...b].map(x=>x>127?x-256:x);
const YouTube={Search:{list:()=>{searches++;return{items:[{id:{videoId:'abcdefghijk'},snippet:{title:'A &amp; B',channelTitle:'C'}},{id:{videoId:'bad'},snippet:{title:'x',channelTitle:'y'}}]}}}};
const ctx={YouTube,console:{log(){},warn(){},error:console.error},Logger:{log(){}},
 PropertiesService:{getScriptProperties:()=>({getProperty:k=>props[k]??null,setProperty:(k,v)=>{props[k]=v}})},
 CacheService:{getScriptCache:()=>({get:k=>cache[k]??null,put:(k,v)=>{cache[k]=v},remove:k=>{delete cache[k]}})},
 LockService:{getScriptLock:()=>({waitLock(){},releaseLock(){}})},
 SpreadsheetApp:{getActiveSpreadsheet:()=>ss,create:()=>ss,openById:()=>ss,flush(){}},
 MailApp:{getRemainingDailyQuota:()=>100,sendEmail:(to,s,b)=>mails.push({to,b})},
 ContentService:{MimeType:{JSON:1},createTextOutput:t=>({setMimeType:()=>t})},
 Utilities:{Charset:{UTF_8:'utf8'},getUuid:()=>crypto.randomUUID(),sleep(){},
  computeHmacSha256Signature:(t,k)=>signed(crypto.createHmac('sha256',k).update(t,'utf8').digest()),
  base64EncodeWebSafe:d=>Buffer.from(typeof d==='string'?d:Uint8Array.from(d.map(x=>x&255))).toString('base64url'),
  base64DecodeWebSafe:s=>signed(Buffer.from(s,'base64url')),
  newBlob:b=>({getDataAsString:()=>Buffer.from(Uint8Array.from(b.map(x=>x&255))).toString('utf8')})},
 UrlFetchApp:{fetch:(u,o)=>{const key=o.headers['x-goog-api-key'];calls.push(key);
  if(key.startsWith('bad'))return{getResponseCode:()=>429,getContentText:()=>'quota'};
  const s={text:'hi',translation:'chào'};
  const out=geminiMode==='chat'?{reply:s,feedback:{has_error:false},suggestions:[s]}:geminiMode==='tr'?{translations:['xin chào']}:
   geminiMode==='pron'?{heard:'hi',overall:150,accuracy:80,words:[{word:'hi',accuracy:80,error:'omission'}]}:
   {title:'T',title_tr:'t',summary:'s',vocab:Array(5).fill({word:'w',meaning:'m',example:'a b'}),sentences:Array(2).fill(s),dialogue:Array(4).fill(s),grammar:[{title:'g',body:'b'}]};
  return{getResponseCode:()=>200,getContentText:()=>JSON.stringify({candidates:[{content:{parts:[{text:JSON.stringify(out)}]}}]})}}}};
vm.createContext(ctx);vm.runInContext(fs.readFileSync(process.argv[2]||require('path').join(__dirname,'..','apps-script','Code.gs'),'utf8'),ctx);
const DEV='a'.repeat(64);
const call=(method,path,body,extra={})=>JSON.parse(ctx.doPost({postData:{contents:JSON.stringify({method,path,body,device:DEV,...extra})}}));
ctx.setup();const admin=props.ADMIN_PASSWORD;
let r=call('POST','v1/auth/register',{email:'A@x.com',password:'password1',display_name:'=HACK()'});assert.equal(r.status,201);
assert(!JSON.stringify(rows).includes('password1'));
assert.equal(call('POST','v1/auth/register',{email:'a@x.com',password:'password1'}).status,409);
assert.equal(call('POST','v1/auth/login',{email:'a@x.com',password:'nope12345'}).status,401);
let token=call('POST','v1/auth/login',{email:'a@x.com',password:'password1'}).body.access_token;
assert.equal(call('GET','v1/me',{},{token}).body.user.email,'a@x.com');
assert.equal(call('GET','v1/me',{},{token:token+'x'}).status,401);
const chat={source_lang:'vi',target_lang:'en',level:'A1',message:'hello'};
assert.equal(call('POST','v1/chat',chat,{token}).status,503);
assert.equal(call('POST','v1/admin/keys',{keys:['x'.repeat(30)]},{admin:'wrong'}).status,401);
r=call('POST','v1/admin/keys',{keys:['bad'+'k'.repeat(30),'good'+'k'.repeat(30)]},{admin});assert.equal(r.body.keys.length,2);
assert(!JSON.stringify(r).includes('k'.repeat(30)));
for(let i=0;i<4;i++){r=call('POST','v1/chat',chat,{token});assert.equal(r.status,200);assert.equal(r.body.reply.text,'hi')}
r=call('POST','v1/chat',{...chat,memory:['Tên là Nam'],friendship:99,jokes:['carrot']},{token});
assert.equal(r.status,200);assert.equal(r.body.reply.mood,'vui');assert.deepEqual(r.body.memory,[]);assert.equal(r.body.joke,'');
r=call('POST','v1/coach',{explain_lang:'vi',target_lang:'en',level:'A0',sentence:'Hello, my name is Lan',heard:'hello',missed:['my','name'],anger:3,previous:[]},{token});
assert.ok(r.status===200||r.status===502,JSON.stringify(r));
assert.equal(call('POST','v1/coach',{explain_lang:'vi',target_lang:'en',sentence:''},{token}).status,422);
const vq={source_lang:'vi',target_lang:'en',level:'A0',topic:'Greetings',kind:'song'};
r=call('POST','v1/videos',vq,{token});assert.equal(r.status,200);assert.deepEqual(r.body.items,[{id:'abcdefghijk',title:'A & B',channel:'C'}]);
assert.equal(call('POST','v1/videos',vq,{token}).body.items.length,1);assert.equal(searches,1);
assert.equal(call('POST','v1/videos',vq).status,401);
geminiMode='pron';r=call('POST','v1/pronunciation',{lang:'en',reference_text:'hi',audio:'QUJD'.repeat(50)},{token});
assert.equal(r.status,200);assert.equal(r.body.overall,100);assert.equal(r.body.words[0].error_type,'Omission');
assert.equal(call('POST','v1/pronunciation',{lang:'en',reference_text:'hi',audio:'x'},{token}).status,422);
geminiMode='tr';assert.deepEqual(call('POST','v1/translate',{from_lang:'en',to_lang:'vi',texts:['hello']},{token}).body.translations,['xin chào']);
geminiMode='lesson';r=call('POST','v1/lessons/generate',{source_lang:'vi',target_lang:'zh',level:'A1',topic:'chợ'},{token});assert.equal(r.status,200);assert.equal(r.body.lesson.vocab.length,5);
assert.equal(call('POST','v1/auth/forgot',{email:'a@x.com'}).status,200);
assert.equal(call('POST','v1/auth/forgot',{email:'none@x.com'}).status,200);assert.equal(mails.length,1);
const code=mails[0].b.match(/\d{8}/)[0];
assert.equal(call('POST','v1/auth/reset',{email:'a@x.com',code:'00000000x',new_password:'newpassword'}).status,400);
assert.equal(call('POST','v1/auth/reset',{email:'a@x.com',code,new_password:'newpassword'}).status,200);
assert.equal(call('GET','v1/me',{},{token}).status,401);
assert.equal(call('POST','v1/auth/reset',{email:'a@x.com',code,new_password:'another123'}).status,400);
assert.equal(call('POST','v1/auth/login',{email:'a@x.com',password:'newpassword'}).status,200);
assert.equal(call('POST','v1/admin/user',{email:'a@x.com',active:false},{admin}).status,200);
assert.equal(call('POST','v1/auth/login',{email:'a@x.com',password:'newpassword'}).status,403);
// Báo cáo nội dung AI, xoá tài khoản.
const reg=e=>call('POST','v1/auth/register',{email:e,password:'password1'},{device:crypto.createHash('sha256').update(e).digest('hex')}).body;
const b=reg('b@x.com'),c=reg('c@x.com');
assert.equal(call('POST','v1/report',{text:'=bad',reason:'x'},{token:b.access_token}).status,200);
assert.equal(reports.length,2);assert.equal(reports[1][1],String(b.user.id));
assert.equal(call('POST','v1/report',{text:'x'}).status,401);
assert.equal(call('POST','v1/auth/delete',{password:'wrong-pass'},{token:b.access_token}).status,403);
assert.equal(call('POST','v1/auth/delete',{password:'password1'},{token:b.access_token}).status,200);
assert.equal(reports.length,1);assert(!rows.some(r=>r[1]==='b@x.com'));
assert.equal(call('GET','v1/me',{},{token:b.access_token}).status,401);
const d=reg('d@x.com');assert(d.user.id>c.user.id);
assert.equal(ctx.deleteFromWeb('d@x.com','nope'),'Email hoặc mật khẩu không đúng.');
assert.equal(ctx.deleteFromWeb('d@x.com','password1'),'Đã xoá tài khoản.');
assert(reg('e@x.com').user.id>d.user.id,'mã người dùng không được dùng lại');
assert.equal(call('GET','v1/me',{},{token:c.access_token}).body.user.email,'c@x.com');
// Chống gian lận
const signup=(email,device)=>call('POST','v1/auth/register',{email,password:'password1'},{device});
const d2='b'.repeat(64),d3='c'.repeat(64);
assert.equal(signup('n@x.com','').status,422);
assert.equal(signup('a@mailinator.com',d2).status,422);
assert.equal(signup('john.doe@gmail.com',d2).status,201);
assert.equal(signup('johndoe+1@gmail.com',d3).status,409);
const second=signup('two@x.com',d2);assert.equal(second.status,201);
for(let i=0;i<5;i++)assert.equal(signup('more'+i+'@x.com',d2).body.error.code,'DEVICE_LIMIT');
assert.equal(signup('again@x.com',d2).body.error.code,'DEVICE_BLOCKED');
assert.equal(fraud.length,2);
assert.equal(call('POST','v1/chat',chat,{token:second.body.access_token,device:d2}).body.error.code,'DEVICE_BLOCKED');
assert.equal(call('POST','v1/chat',chat,{token:second.body.access_token,device:''}).body.error.code,'UPDATE_REQUIRED');
// Hai tài khoản cùng máy dùng chung hạn mức
geminiMode='chat';
const p=signup('p@x.com',d3).body.access_token,q=signup('q@x.com',d3).body.access_token;
assert.equal(call('POST','v1/chat',chat,{token:p,device:d3}).status,200);
const dr=devices.find(r=>r[0]===d3);dr[3]=JSON.stringify({chat:40});
assert.equal(call('POST','v1/chat',chat,{token:q,device:d3}).body.error.code,'QUOTA_EXCEEDED');
console.log('ALL PASSED');
