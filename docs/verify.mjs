// Requires Node.js 20+ and a disposable, local DocTrace instance.
import {randomUUID} from 'node:crypto';
import assert from 'node:assert/strict';
const url='http://127.0.0.1:'+(Number(process.argv[2])||8080)+'/api/';
let cookie='';
async function api(path,data) {
 const multipart=data instanceof FormData;
 const response=await fetch(url+path,{method:data?'POST':'GET',headers:{cookie,...(multipart?{}:{'Content-Type':'application/json'})},body:multipart?data:JSON.stringify(data)});
 cookie=response.headers.get('set-cookie')?.split(';')[0]||cookie;
 const body=await response.json();
 if(!body.success)throw Error(path+' '+body.message);
 return body.data;
}
await api('auth/register',{loginId:'demo'+Date.now(),name:'课程体验者',password:randomUUID()});
const kb=await api('kb',{name:'数据库复习',scope:'PRIVATE'});
const form=new FormData();
const text='1.1 联合索引\n联合索引按列顺序排列。索引 (user_id, created_at) 首先按用户分组，再按时间排序，适合查询指定用户的近期问答记录。\n\n1.2 事务回滚\n转账需要同时完成扣款和入账。任一步失败时，回滚事务可撤销未提交的修改。';
form.append('knowledgeBaseId',String(kb.id));form.append('title','数据库原理复习讲义');
form.append('file',new Blob([text],{type:'text/plain'}),'database.txt');
const doc=await api('documents',form);
const question='联合索引按什么顺序排列？';
const result=await api('chat/ask',{question});
const s=result.sources.find(s=>s.documentName==='数据库原理复习讲义');
assert(s?.segmentId,'missing citation');
const original=await api('documents/chunks/'+encodeURIComponent(s.segmentId)+'/content');
assert(JSON.stringify(original).includes('联合索引'));

cookie='';
await api('auth/register',{loginId:'peer'+Date.now(),name:'其他学生',password:randomUUID()});
const peer=await api('chat/ask',{question});
assert(!peer.sources.some(item=>item.documentId===s.documentId));
for(const path of ['documents/'+s.documentId+'/chunks','documents/'+s.documentId+'/file','documents/chunks/'+encodeURIComponent(s.segmentId)+'/content']){
 const res=await fetch(url+path,{headers:{cookie}});
 const data=await res.text();
 assert(!data.includes('联合索引'));
 assert([403,404].includes(res.status)||JSON.parse(data).success===false);
}
console.log(JSON.stringify({question,mode:result.mode,answer:result.answer,source:s.documentName,heading:s.heading,retrieval:s.retrievalMethod,sourceVerified:true,peerBlocked:true},null,2));
