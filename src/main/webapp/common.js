export const $ = id => document.getElementById(id);
export function newRequestId() {
  const bytes=crypto.getRandomValues(new Uint8Array(16));
  bytes[6]=(bytes[6]&15)|64; bytes[8]=(bytes[8]&63)|128;
  const hex=Array.from(bytes,n=>n.toString(16).padStart(2,'0')).join('');
  return [hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-');
}
const currency=new Intl.NumberFormat('vi-VN',{style:'currency',currency:'VND'});
const timestamp=new Intl.DateTimeFormat('vi-VN',{dateStyle:'short',timeStyle:'short',timeZone:'Asia/Ho_Chi_Minh'});
export const money = value => currency.format(value);
export const date = value => value ? timestamp.format(new Date(value+'Z')) : '—';
export const normalizeSearch = text => text.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{M}/gu,'').replaceAll('đ','d');
export const statuses = {pending:'Chờ xác nhận',accepted:'Đã nhận',preparing:'Đang pha',ready:'Sẵn sàng',served:'Đã giao món',cancelled:'Đã hủy'};
export const channels = {table:'Tại bàn qua QR',pickup:'Đặt trước',counter:'Tại quầy'};
export function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text != null) node.textContent = text;
  if (className) node.className = className;
  return node;
}
export function box(className, ...children) {
  const node = el('div', null, className);
  node.append(...children);
  return node;
}
export function button(label,action,cls='button') {
  const b=el('button',label,cls); b.type='button'; b.addEventListener('click',action); return b;
}
export function icon(name) {
  const ns='http://www.w3.org/2000/svg', svg=document.createElementNS(ns,'svg'), use=document.createElementNS(ns,'use');
  svg.setAttribute('aria-hidden','true'); use.setAttribute('href','#'+name); svg.append(use); return svg;
}
export function iconButton(name,label,action) {
  const b=button('',action,'icon'); b.title=label; b.setAttribute('aria-label',label); b.append(icon(name)); return b;
}
export function input(label,name,type='text',value='',required=true,limits={}) {
  const wrapper=el('label',label), field=el('input'); field.name=name; field.type=type; field.required=required;
  if(type==='checkbox') {field.checked=Boolean(value); wrapper.classList.add('check-field'); wrapper.prepend(field);}
  else {field.value=value; wrapper.append(field);}
  Object.assign(field,limits);
  return wrapper;
}
export function select(label,name,options,value='') {
  const wrapper=el('label',label), field=el('select'); field.name=name; field.required=true;
  for(const [key,text] of options) {const option=el('option',text); option.value=key; field.append(option);}
  if(options.some(([key])=>String(key)===String(value))) field.value=value;
  wrapper.append(field); return wrapper;
}
export function link(text,url,cls='') {const a=el('a',text,cls); a.href=url; return a;}
export async function api(path,data) {
  let response;
  try {
    response=await fetch('api/'+path,data===undefined?undefined:{
      method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)
    });
  } catch {
    throw new Error('Chưa kết nối được máy chủ. Vui lòng thử lại.');
  }
  const body=await response.json().catch(()=>null);
  if(!response.ok || body===null) {
    const error=new Error(body?.error || 'Chưa kết nối được máy chủ.');
    error.code=body?.code;
    throw error;
  }
  return body;
}
export function form(fields,label,submit) {
  const f=el('form',null,'stack'), error=el('p','', 'error'), send=el('button',label,'button');
  error.setAttribute('role','alert'); error.hidden=true; send.type='submit';
  f.append(...fields,error,send);
  f.addEventListener('submit',async event=>{
    event.preventDefault();
    if(send.disabled) return;
    error.hidden=true; send.disabled=true;
    f.setAttribute('aria-busy','true');
    send.textContent='Đang xử lý…';
    try {
      const values=new FormData(f);
      await submit(Object.fromEntries(values),f,values);
    }
    catch(ex) {error.textContent=ex.message; error.hidden=false;}
    finally {send.disabled=false;send.textContent=label;f.removeAttribute('aria-busy');}
  });
  return f;
}

export function newPasswordForm(fields, label, submit) {
  const options = {autocomplete:'new-password', maxLength:128};
  return form([...fields,
    input('Mật khẩu mới','password','password','',true,{...options,minLength:8}),
    input('Nhập lại mật khẩu mới','confirm','password','',true,options)
  ],label,(data,element)=>{
    if(data.password!==data.confirm) throw new Error('Mật khẩu nhập lại chưa khớp.');
    return submit(data,element);
  });
}

export function changePasswordForm(onSaved) {
  const current = input('Mật khẩu hiện tại','currentPassword','password','',true,
    {autocomplete:'current-password',maxLength:128});
  return newPasswordForm([current],'Lưu mật khẩu',async({currentPassword,password},element)=>{
    await api('password',{currentPassword,password});
    await onSaved(element);
  });
}

export function orderItems(order,withPrices=true,withUnitPrice=false) {
  const list=el('ul');
  for (const item of order.items || []) {
    let label = `${item.quantity} × ${item.product_name}`;
    if (withUnitPrice) label += ' · Đơn giá '+money(item.unit_price);
    if (withPrices) label += ' · ' + money(item.unit_price * item.quantity);
    if (item.sugar != null && item.sugar !== '') label += ` · Đường ${item.sugar}%`;
    if (item.ice != null && item.ice !== '') label += ` · Đá ${item.ice}%`;
    list.append(el('li', label));
  }
  return list;
}

export function pollVisible(load, canRepeat, canResume=canRepeat) {
  const resume=()=>{if(!document.hidden && canResume()) load();};
  const timer=setInterval(()=>{if(canRepeat()) resume();},10000);
  document.addEventListener('visibilitychange',resume);
  return ()=>{
    clearInterval(timer);
    document.removeEventListener('visibilitychange',resume);
  };
}

export function orderView(order,withUnitPrice=false) {
  const detail=box('stack order-detail',
    el('p',channels[order.channel]+(order.table_name?' · '+order.table_name:'')+(order.starts_at?' · '+date(order.starts_at):''),'muted'),
    el('strong',statuses[order.status],'status '+order.status),orderItems(order,true,withUnitPrice),el('strong','Tổng '+money(order.total)));
  if(order.pickup_code) detail.append(el('p','Mã nhận món: '+order.pickup_code,'notice'));
  if(order.arrived_at && order.pickup_deadline) {
    let arrival = 'Trong giờ nhận';
    if (order.arrived_at < order.starts_at) arrival = 'Đến sớm';
    else if (order.arrived_at > order.pickup_deadline) arrival = 'Đến muộn';
    detail.append(el('p',arrival+' · '+date(order.arrived_at),'muted'));
  }
  if(order.pickup_disposition==='no_show') detail.append(el('p','Khách không đến nhận','muted'));
  if(order.cancel_reason) detail.append(el('p','Lý do hủy: '+order.cancel_reason,'muted'));
  if(order.amount_received>0 && !order.invoice)
    detail.append(el('p','Đã thu '+money(order.amount_received)+' · Còn '+money(order.balance_due),'notice'));
  if(order.invoice) detail.append(el('p','Hóa đơn #'+order.invoice.id+' · '+(order.invoice.method==='cash'?'Tiền mặt':'Chuyển khoản')+' · '+date(order.invoice.paid_at)+' · '+order.invoice.staff_name,'success'));
  return detail;
}
