import {$,api,box,button,changePasswordForm,date,el,form,icon,iconButton,input,link,money,newPasswordForm,newRequestId,normalizeSearch,orderView,pollVisible,select} from './common.js?v=11';

const query = new URLSearchParams(location.search);
const tableCode = query.get('table'), orderCode = query.get('order');
const counter = query.get('mode') === 'counter';
const editId = counter ? query.get('edit') : null;
const storageKey='fpoly-coffee-cart';
const catalog=new Map();
let categories=[], cart=editId?[]:readCart(), category=0, table=null, session={role:'guest'}, requestId=null, toastTimer;
let editOrder;
let menuReady=false, busy=false;
const dialog=$('dialog'), body=$('dialog-body');
let stopTracking;
const byName=(a,b)=>a.name.localeCompare(b.name,'vi')||a.id-b.id;
const menuSorts={name:byName,'price-asc':(a,b)=>a.price-b.price||byName(a,b),'price-desc':(a,b)=>b.price-a.price||byName(a,b)};

function readCart() {
  try {
    const data=JSON.parse(localStorage.getItem(storageKey)??localStorage.getItem('an-nhien-cart'));
    return Array.isArray(data)?data.filter(x=>x && Number.isInteger(x.id) && Number.isInteger(x.quantity)
      && x.quantity>=1 && x.quantity<=20 && typeof x.sugar==='string' && typeof x.ice==='string').slice(0,30):[];
  } catch {return [];}
}
function syncCart(reset=true) {
  if(reset) requestId=null;
  if(!editId)try {localStorage.setItem(storageKey,JSON.stringify(cart));} catch { /* storage is optional */ }
  $('count').textContent=cart.reduce((sum,row)=>sum+row.quantity,0);
  $('mobile-cart').hidden=!cart.length;
  $('mobile-total').textContent=money(cartTotal());
  renderBasket();
}
function open(title,...content) {
  stopTracking?.();
  stopTracking=null;
  delete dialog.dataset.authView;
  $('dialog-title').textContent=title; body.replaceChildren(...content);
  if(!dialog.open) dialog.showModal();
}
function toast(message) {
  clearTimeout(toastTimer); $('toast').textContent=message; $('toast').hidden=false;
  toastTimer=setTimeout(()=>$('toast').hidden=true,2600);
}
function options(raw) {return raw ? raw.split(',') : [''];}
function compatible(product,row) {return options(product.sugar).includes(row.sugar) && options(product.ice).includes(row.ice);}
function cartTotal() {return cart.reduce((sum,row)=>sum+(catalog.get(row.id)?.price??0)*row.quantity,0);}

function renderMenu() {
  for(const filter of $('filters').children) filter.setAttribute('aria-pressed',String(Number(filter.dataset.category)===category));
  const search=normalizeSearch($('search').value.trim());
  const items=[...catalog.values()].filter(p=>(!category || p.category_id===category) && normalizeSearch(p.name+' '+p.description).includes(search));
  const sort=menuSorts[$('menu-sort').value];
  if(sort) items.sort(sort);
  $('products').replaceChildren(...items.map((p,index)=>{
    const card=el('article',null,'product'), photo=box('photo',icon('coffee'));
    if(p.image && /^[a-z0-9-]+$/.test(p.image)) {
      const img=el('img'); img.src='images/'+p.image+'.jpg'; img.alt=p.name;
      if(index>=3) img.loading='lazy'; img.addEventListener('error',()=>img.remove()); photo.append(img);
    }
    const line=box('price-line',el('strong',money(p.price)),iconButton('plus','Chọn '+p.name,()=>customize(p)));
    card.append(photo,box('product-copy',el('h3',p.name),el('p',p.description),line));
    return card;
  }));
  $('menu-status').hidden=items.length>0;
  $('menu-status').textContent=items.length?'':'Không có món phù hợp.';
  $('result-count').textContent=items.length+' món';
}
function renderFilters() {
  $('filters').replaceChildren(...[[0,'Tất cả'],...categories.map(x=>[x.id,x.name])].map(([id,label])=>{
    const filter=button(label,()=>{category=id;renderMenu();},'');
    filter.dataset.category=id; return filter;
  }));
}
function customize(p) {
  if(busy) return;
  const fields=[];
  for(const [name,key] of [['Đường','sugar'],['Đá','ice']]) {
    if(!p[key]) continue;
    const levels=options(p[key]);
    fields.push(select(name,key,levels.map(value=>[value,value+'%']),levels.at(-1)));
  }
  fields.push(input('Số lượng','quantity','number',1,true,{min:1,max:20}));
  const f=form(fields,'Thêm vào giỏ',data=>{
    const quantity=Number(data.quantity),row={id:p.id,sugar:data.sugar??'',ice:data.ice??'',quantity};
    const same=cart.find(x=>x.id===row.id && x.sugar===row.sugar && x.ice===row.ice);
    if(!Number.isInteger(quantity)||quantity<1||(same?.quantity??0)+quantity>20) throw new Error('Mỗi lựa chọn tối đa 20 phần.');
    if(!same && cart.length>=30) throw new Error('Giỏ đã đủ 30 dòng món.');
    if(same) same.quantity+=quantity; else cart.push(row);
    syncCart(); dialog.close(); toast('Đã thêm '+p.name);
  });
  open(p.name,el('p',money(p.price),'muted'),f);
}
function showCart() {
  if(busy) return;
  open('Giỏ hàng',basketContents());
}
function renderBasket() {$('basket-body').replaceChildren(basketContents());}
function basketContents() {
  if(!menuReady) return el('p','Đang chờ thực đơn.','muted');
  const rows=el('div',null,'stack');
  if(!cart.length) return box('empty-basket',icon('bag'),el('p','Giỏ hàng đang trống.'));
  let valid=true;
  for(const [index,row] of cart.entries()) {
    const p=catalog.get(row.id), ok=p && compatible(p,row);
    valid &&= Boolean(ok);
    const info=box('',el('strong',p?.name??'Món đã ngừng bán'),
      el('p',ok?[row.sugar&&'Đường '+row.sugar+'%',row.ice&&'Đá '+row.ice+'%',money(p.price*row.quantity)].filter(Boolean).join(' · '):'Bỏ món này và chọn lại.','muted'));
    const minus=iconButton('minus','Giảm '+(p?.name??'món'),()=>changeQuantity(index,-1,minus));
    const plus=iconButton('plus','Tăng '+(p?.name??'món'),()=>changeQuantity(index,1,plus));
    minus.dataset.step='minus-'+index;
    plus.dataset.step='plus-'+index;
    plus.disabled=row.quantity>=20;
    rows.append(box('cart-line',info,box('stepper',minus,el('b',row.quantity),plus)));
  }
  const place=button(editId?'Xem thay đổi':'Tiếp tục đặt món',checkout);
  const tableInvalid = tableCode && !table;
  place.disabled=!valid || tableInvalid || (Boolean(editId)&&!editOrder);
  const total=box('split total',el('span','Tạm tính'),el('strong',money(cartTotal())));
  rows.append(total,place);
  if(tableInvalid) rows.append(el('p','Mã bàn không còn hiệu lực. Hãy quét mã mới tại bàn.','error'));
  return rows;
}
function changeQuantity(index,delta,source) {
  if(busy) return;
  const inDialog=dialog.contains(source);
  const row=cart[index];
  row.quantity+=delta;
  if(row.quantity===0) cart.splice(index,1);
  syncCart();
  if(inDialog) showCart();
  const scope=inDialog?body:$('basket-body');
  (scope.querySelector('[data-step="'+source.dataset.step+'"]:not(:disabled)')
    ??scope.querySelector('button:not(:disabled)')
    ??(inDialog?$('dismiss'):$('cart'))).focus();
}
function phoneField(label='Số điện thoại') {
  return input(label, 'phone', 'tel', '', true,
    {autocomplete:'tel', inputMode:'numeric', maxLength:15, pattern:'[0-9]{9,15}', title:'Nhập từ 9 đến 15 chữ số'});
}

async function receiveOptions() {
  if (editOrder) {
    const destination = editOrder.table_name ? ' · ' + editOrder.table_name : '';
    return {channel:'counter', fields:[el('p', 'Đơn #' + editOrder.id + destination, 'notice')]};
  }
  if (table) return {channel:'table', fields:[el('p', 'Phục vụ tại ' + table.name, 'notice')]};
  if (counter && ['manager','staff'].includes(session.role)) {
    const tables = await api('tables');
    const field = select('Nhận món', 'tableId', [['','Mang về ngay'], ...tables.map(row => [row.id, row.name])]);
    field.querySelector('select').required = false;
    return {channel:'counter', fields:[field]};
  }
  const slots = (await api('slots')).filter(slot => slot.remaining > 0);
  if (!slots.length) throw new Error('Hiện chưa có khung giờ còn chỗ.');
  const options = slots.map(slot => [slot.id, `${date(slot.starts_at)} · còn ${slot.remaining} chỗ`]);
  const name = session.role === 'customer' ? session.name : '';
  return {channel:'pickup', fields:[
    el('p','Nhận món theo mã đặt trước rồi thanh toán tại quầy.','notice'),
    select('Giờ nhận','slot',options), input('Họ và tên','name','text',name), phoneField()
  ]};
}

async function submitOrder(data, channel, items, expectedTotal) {
  if (busy) return;
  busy = true;
  $('dismiss').disabled = true;
  requestId ??= newRequestId();
  if (data.tableId === '') data.tableId = null;
  const draft = editOrder;
  const payload = {requestId, items, expectedTotal};
  try {
    const saved = draft
      ? await api('order-edit', {...payload, id:draft.id, revision:draft.content_revision})
      : await api('orders', {...data, ...payload, channel, table:tableCode});
    editOrder = null;
    cart = [];
    syncCart();
    if (draft) {
      open('Đã cập nhật đơn #' + saved.id, el('p','Tổng '+money(saved.total)), link('Về Vận hành','operations.html','button'));
    } else {
      showOrderConfirmation(saved);
    }
  } catch (error) {
    if (error.code !== 'PRICE_CHANGED') throw error;
    await loadMenu();
    requestId = null;
    open('Giỏ hàng', el('p','Giá đã được cập nhật. Vui lòng kiểm tra và xác nhận lại.','notice'), basketContents());
  } finally {
    busy = false;
    $('dismiss').disabled = false;
  }
}

function showOrderConfirmation(order) {
  const url = new URL('./', location.href);
  url.searchParams.set('order', order.token);
  const content = [el('p', 'Tổng ' + money(order.total))];
  if (order.pickup_code) content.push(el('strong', 'Mã nhận món: ' + order.pickup_code));
  content.push(link('Theo dõi đơn', url.href, 'button'), button('Sao chép liên kết', async () => {
    try {
      await navigator.clipboard.writeText(url.href);
      toast('Đã sao chép liên kết');
    } catch { toast('Mở liên kết để sao chép từ thanh địa chỉ.'); }
  }, 'button secondary'));
  open('Đã nhận đơn #' + order.id, ...content);
}

async function checkout() {
  if(busy) return;
  const progress = el('p','Đang kiểm tra thông tin…','muted');
  const back = button('Về giỏ hàng',showCart,'button secondary');
  open('Nhận món',progress);
  try {
    const {fields, channel} = await receiveOptions();
    if(!dialog.open || !progress.isConnected) return;
    const items=cart.map(row=>({...row,expectedPrice:catalog.get(row.id).price}));
    const expectedTotal=cartTotal();
    const label = editOrder ? 'Lưu thay đổi' : 'Xác nhận đặt món';
    const f = form(fields, label, data => submitOrder(data, channel, items, expectedTotal));
    f.addEventListener('input',()=>requestId=null);
    open('Nhận món',el('strong','Tạm tính '+money(expectedTotal)),f,back);
  } catch(ex) {
    if(dialog.open && progress.isConnected) open('Nhận món',el('p',ex.message,'error'),back);
  }
}
function track(code) {
  const created=el('p',null,'muted'), message=el('p','Đang tải đơn…','muted');
  message.setAttribute('role','status');
  const detail=el('div'), refreshButton=iconButton('refresh','Cập nhật trạng thái',refresh);
  open('Theo dõi đơn',box('split',created,refreshButton),message,detail);
  let loading=false, previous, finished=false;
  stopTracking=pollVisible(refresh,()=>previous&&!finished,()=>!finished);
  const active=()=>dialog.open && detail.isConnected;
  async function refresh() {
    if(!active()||loading) return;
    loading=true;refreshButton.disabled=true;
    try {
      const order=await api('order?code='+encodeURIComponent(code));
      if(!active()) return;
      const current=JSON.stringify(order);
      if(current!==previous) {
        $('dialog-title').textContent='Đơn #'+order.id;
        created.textContent=date(order.created_at);
        const view=orderView(order);
        if(order.channel==='table' && order.can_request_checkout && !order.invoice) {
          if(order.checkout_requested)view.append(el('p','Đã gửi yêu cầu tính tiền.','success'));
          else view.append(form([],'Yêu cầu tính tiền',async()=>{await api('checkout',{code});await refresh();}));
        }
        detail.replaceChildren(view);
      }
      message.textContent=previous&&current!==previous?'Trạng thái đơn đã cập nhật.':'';
      previous=current;
      message.className='muted';
      finished=order.status==='cancelled'||(order.status==='served'&&Boolean(order.invoice));
    } catch(ex) {
      if(active()) {message.textContent=ex.message;message.className='error';}
    } finally {
      refreshButton.disabled=false;loading=false;
    }
  }
  refresh();
}
function openAuth(view,title,...content) {
  open(title,...content);
  dialog.dataset.authView=view;
  body.scrollTop=0;
  $('dialog-title').focus({preventScroll:true});
}
function forgotPassword(login) {
  const contact=login.includes('@')?login:'';
  const f=form([input('Email đã đăng ký','contact','email',contact,true,
    {autocomplete:'email',maxLength:254,autocapitalize:'none',spellcheck:false})],
    'Gửi mã khôi phục',async({contact},element)=>{
      await api('password-recovery',{contact});
      if(dialog.open&&element.isConnected) recoverPassword(contact);
    });
  f.classList.add('auth-form');
  openAuth('recovery','Quên mật khẩu',
    el('p','Mã khôi phục sẽ được gửi đến email này.','auth-recovery-copy'),f,
    button('Tôi đã có mã',()=>recoverPassword(f.elements.contact.value),'button secondary auth-switch'),
    button('Quay lại đăng nhập',()=>credentials(false,login),'button secondary auth-switch'));
}
function recoverPassword(contact) {
  const codeField=input('Mã khôi phục','code','text','',true,
    {autocomplete:'one-time-code',maxLength:16,autocapitalize:'none',spellcheck:false});
  const f=newPasswordForm([codeField],'Đặt mật khẩu mới',async({code,password},element)=>{
    await api('password-recovery/confirm',{code,password});
    if(dialog.open&&element.isConnected) credentials(false,contact.includes('@')?contact:'');
    toast('Đã đặt mật khẩu mới. Bạn có thể đăng nhập.');
  });
  f.classList.add('auth-form');
  openAuth('recovery','Đặt lại mật khẩu',
    el('p','Nếu email khớp, bạn sẽ nhận mã có hiệu lực trong 10 phút.','auth-recovery-copy'),f,
    button('Quay lại',()=>forgotPassword(contact),'button secondary auth-switch'));
}
function credentials(register=false,login='') {
  const fields=[
    input(register?'Tên đăng nhập':'Tên đăng nhập hoặc email','login','text',login,true,
      {autocomplete:'username',autocapitalize:'none',spellcheck:false,maxLength:register?64:254}),
    input('Mật khẩu','password','password','',true,{autocomplete:register?'new-password':'current-password',maxLength:128})
  ];
  if(register) fields.unshift(input('Họ và tên','name','text','',true,{autocomplete:'name',maxLength:100}),
    input('Gmail (bắt buộc)','email','email','',true,{autocomplete:'email',maxLength:254,
      pattern:'.+@[gG][mM][aA][iI][lL][.][cC][oO][mM]',title:'Nhập địa chỉ @gmail.com'}),
    phoneField('Số điện thoại (bắt buộc)'));
  const f=form(fields,register?'Tạo tài khoản':'Đăng nhập',async data=>{
    if(register) await api('register',data);
    if(!dialog.open||!f.isConnected) return;
    session=await api('login',{login:data.login,password:data.password});
    updateSession();
    if(dialog.open&&f.isConnected) await account();
  });
  f.classList.add('auth-form');
  const submitBusy=()=>f.getAttribute('aria-busy')==='true';
  const switchView=button(register?'Quay lại đăng nhập':'Tạo tài khoản',()=>{
    if(!submitBusy()) credentials(!register);
  },'button secondary auth-switch');
  if (register) {
    openAuth('register','Đăng ký thành viên',f,switchView);
    return;
  }
  const recovery = box('auth-recovery',button('Bạn quên mật khẩu?', () => {
    if (!submitBusy()) forgotPassword(f.elements.login.value);
  }, 'auth-recovery-link'));
  openAuth('login','Đăng nhập',f,recovery,box('auth-actions',switchView,demoAccounts(f)));
}

function demoAccounts(formElement) {
  const shortcuts = el('details', null, 'auth-shortcuts');
  const accounts = el('div', null, 'login-accounts');
  const local = ['localhost','127.0.0.1','[::1]'].includes(location.hostname);
  const feedback = el('p', null, 'muted login-feedback');
  const {login:loginField, password:passwordField} = formElement.elements;
  const busyForm = () => formElement.getAttribute('aria-busy') === 'true';
  feedback.setAttribute('role', 'status');
  feedback.hidden = true;
  let version = 0;
  formElement.addEventListener('input', () => { version++; feedback.hidden = true; });
  accounts.setAttribute('role', 'group');
  accounts.setAttribute('aria-label', 'Tài khoản vận hành');
  async function fill(login) {
    if (busyForm()) return;
    const requested = ++version;
    feedback.hidden = true;
    if (loginField.value !== login) passwordField.value = '';
    loginField.value = login;
    passwordField.focus();
    if (!local || passwordField.value) return;
    const stillOpen = () => requested === version && dialog.open && formElement.isConnected;
    try {
      const {password} = await api('demo-password', {login});
      if (stillOpen() && !busyForm()) passwordField.value = password;
    } catch {
      if (!stillOpen()) return;
      feedback.textContent = 'Không có mật khẩu mẫu. Vui lòng nhập mật khẩu hiện tại.';
      feedback.hidden = false;
    }
  }
  for (const [login,label] of [['admin','Admin · Quản lý'],['staff','Staff · Nhân viên']])
    accounts.append(button(label, () => fill(login), 'button secondary small'));
  accounts.append(feedback);
  shortcuts.append(el('summary','Tài khoản vận hành'), accounts);
  return shortcuts;
}
function changeCustomerPassword(back) {
  const currentSession=session;
  const f=changePasswordForm(async element=>{
    if(session!==currentSession) return;
    session.password_change_required=false;
    toast('Đã đổi mật khẩu.');
    if(dialog.open&&element.isConnected) await account();
  });
  f.classList.add('auth-form');
  const content=[f,back];
  if(session.password_change_required) content.unshift(el('p','Nhập mật khẩu tạm thời vào ô mật khẩu hiện tại, rồi đặt mật khẩu mới để tiếp tục.','auth-recovery-copy'));
  openAuth('password','Đổi mật khẩu',...content);
}
async function account() {
  if(session.role==='guest') {credentials();return;}
  const actions=el('div',null,'split');
  if(['staff','manager'].includes(session.role)) actions.append(link('Vận hành quán',session.role==='manager'?'manager/categories':'operations.html','button'));
  const signOut=button('Đăng xuất',async()=>{try{await api('logout',{});session={role:'guest'};updateSession();dialog.close();}catch(ex){toast(ex.message);}},'button secondary');
  if(session.role==='customer'&&session.password_change_required) {changeCustomerPassword(signOut);return;}
  actions.append(signOut);
  if(session.role!=='customer') {open(session.name,actions);return;}
  actions.prepend(button('Đổi mật khẩu',()=>changeCustomerPassword(button('Quay lại tài khoản',account,'button secondary auth-switch')),'button secondary'));
  const history=el('div',null,'stack');
  open(session.name,actions,history);
  const list=el('div',null,'stack'), state=el('p',null,'muted');
  const more=button('Xem thêm đơn',load,'button secondary');
  more.hidden=true;
  state.setAttribute('role','status');
  history.append(el('h3','Lịch sử đơn'),list,state,more);
  let cursor;
  async function load() {
    more.disabled=true;
    state.hidden=false;state.textContent='Đang tải lịch sử đơn…';
    try {
      const params=new URLSearchParams({view:'page'});
      if(cursor) params.set('before',cursor);
      const page=await api('history?'+params);
      if(!history.isConnected || !dialog.open) return;
      for(const order of page.orders) {
        list.append(box('order-card stack',el('strong','#'+order.id+' · '+date(order.created_at)),orderView(order),
          button('Đặt lại',()=>reorder(order),'button secondary')));
      }
      state.hidden=list.childElementCount>0;
      state.textContent=state.hidden?'':'Bạn chưa có đơn hàng.';
      cursor=page.nextBefore;
      more.hidden=!cursor;more.textContent='Xem thêm đơn';
    } catch(ex) {state.textContent=ex.message;more.hidden=false;more.textContent='Thử lại';}
    finally {more.disabled=false;}
  }
  await load();
}
function orderToCart(order) {
  return (order.items||[]).map(row=>({id:row.product_id,quantity:row.quantity,sugar:row.sugar,ice:row.ice}));
}
function reorder(order) {
  const previous=orderToCart(order);
  const items=previous.filter(row=>{
    const product=catalog.get(row.id);
    return product && compatible(product,row);
  });
  if(!items.length) {toast('Các món hoặc tùy chọn của đơn cũ cần chọn lại.');return;}
  cart=items;syncCart();showCart();
  const omitted=previous.length-items.length;
  toast(omitted?'Đã tạo giỏ theo giá mới. '+omitted+' dòng cần chọn lại.':'Đã tạo giỏ theo giá hiện hành.');
}
function updateSession() {
  $('ops-link').hidden=!['manager','staff'].includes(session.role);
  if(counter && !tableCode) setOrderMode($('ops-link').hidden?'Đặt trước · Nhận tại quầy':'Lập đơn tại quầy');
}
function setOrderMode(text) {
  $('order-mode').lastElementChild.textContent=text;
  $('mobile-mode').textContent=text;
}
async function loadMenu() {
  const menu=await api('menu');
  categories=menu.categories;catalog.clear();for(const p of menu.products)catalog.set(p.id,p);
  if(!categories.some(item=>item.id===category)) category=0;
  menuReady=true;syncCart(false);renderFilters();renderMenu();
}
async function start() {
  try {await loadMenu();}
  catch(ex) {
    $('menu-status').hidden=false;
    $('menu-status').replaceChildren(el('span',ex.message+' '),button('Thử lại',start,'button secondary small'));
  }
  try {
    session=await api('session');updateSession();
    if(session.role==='customer'&&session.password_change_required&&!dialog.open) await account();
  } catch { /* Guest ordering can still use the catalog. */ }
  if(editId) {
    try {
      const existing=await api('orders?id='+encodeURIComponent(editId));
      if(existing.channel!=='counter' || existing.status!=='pending' ||
          (session.role!=='manager' && session.id!==existing.staff_id)) throw new Error('Đơn này đã được tiếp nhận hoặc bạn không có quyền sửa.');
      editOrder=existing;
      cart=orderToCart(existing);
      setOrderMode('Sửa món đơn #'+existing.id);syncCart();showCart();
    } catch(ex) {
      open('Sửa món',el('p',ex.message,'error'),link('Về Vận hành','operations.html','button secondary'));
    }
    return;
  }
  if(tableCode) {
    try {table=await api('table?code='+encodeURIComponent(tableCode));setOrderMode('Phục vụ tại '+table.name);}
    catch(ex){table=null;setOrderMode(ex.message);}
    renderBasket();
  }
  if(orderCode) track(orderCode);
}
$('dismiss').addEventListener('click',()=>{if(!busy)dialog.close();});
dialog.addEventListener('cancel',event=>{if(busy)event.preventDefault();});
dialog.addEventListener('close',()=>{if(!dialog.open)stopTracking?.();});
$('search').addEventListener('input',()=>{if(menuReady)renderMenu();});
$('menu-sort').addEventListener('change',()=>{if(menuReady)renderMenu();});
$('cart').addEventListener('click',showCart);
$('mobile-cart').addEventListener('click',showCart);
$('account').addEventListener('click',account);
if(tableCode) setOrderMode('Đang xác nhận mã bàn…');
syncCart(false);
start();
