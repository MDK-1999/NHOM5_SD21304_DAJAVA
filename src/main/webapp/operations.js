import {$,api,box,button,changePasswordForm,channels,date,el,form,icon,input,link,money,newRequestId,orderItems,orderView,pollVisible,select,statuses} from './common.js?v=11';

const workspace=$('workspace'), editor=$('editor'), editorBody=$('editor-body');
const sections={queue:'Hàng đợi',kitchen:'Pha chế',menu:'Thực đơn',tables:'Bàn & QR',slots:'Giờ nhận',people:'Nhân sự & khách',stock:'Kho',report:'Doanh thu'};
const nextStatus={pending:'accepted',accepted:'preparing',preparing:'ready',ready:'served'};
const nextLabel={accepted:'Nhận đơn',preparing:'Bắt đầu pha',ready:'Sẵn sàng',served:'Giao món'};
let session, tab='queue', loadId=0;
let stopKitchen=()=>{};
const queueFilter={status:'',channel:'',search:'',view:'',page:1};
const tableFilters=new Map();

function notice(text='',error=false) {
  $('notice').textContent=text; $('notice').classList.toggle('error',error); $('notice').hidden=!text;
}
function open(title,...nodes) {
  $('editor-title').textContent=title;editorBody.replaceChildren(...nodes);
  if(!editor.open)editor.showModal();
}
function panel(title,action,children) {
  const section=el('section',null,'stack');
  const heading=box('split',el('h2',title));
  if(action) heading.append(action);
  section.append(heading,...children);
  return section;
}
function grid(headers,rows) {
  if(!rows.length)return el('p','Chưa có dữ liệu.','empty-table muted');
  const table=el('table',null,'data'), line=table.createTHead().insertRow();
  for(const title of headers) {
    const cell=el('th',title);cell.scope='col';line.append(cell);
  }
  const body=table.createTBody();
  for(const row of rows) {
    const tr=body.insertRow();
    for(const value of row) tr.insertCell().append(value??'—');
  }
  return box('scroll-table',table);
}
function tablePanel(title, headers, rows, action = null) {
  return panel(title, action, [grid(headers, rows)]);
}
function actions(...buttons) {return box('table-actions',...buttons.filter(Boolean));}
function status(name) {return el('span',statuses[name],'status '+name);}
function isActive(row) {return el('span',row.active?'Đang bật':'Đã tắt','status '+(row.active?'':'cancelled'));}
function small(label,click) {return button(label,click,'button secondary small');}
function pageLinks(turn) {
  const previous = small('Trang trước', () => turn(-1));
  const next = small('Trang sau', () => turn(1));
  function update(page, hasNext, busy = false) {
    previous.disabled = busy || page === 1;
    next.disabled = busy || !hasNext;
  }
  return {element: actions(previous, next), update};
}
async function saveAndRefresh(path,payload) {
  const result=await api(path,payload);
  editor.close();await render();
  return result;
}
function manageAction(label,payload,message) {
  return form([],label,async()=>{
    await saveAndRefresh('manage',payload);
    notice(message);
  });
}
function confirmDeactivate(row,label,entity,message) {
  open(label,el('p',label+' “'+row.name+'”?','notice'),manageAction(label,{entity,id:row.id},message));
}
function retryable() {
  let previous,requestId;
  return payload=>{
    const current=JSON.stringify(payload);
    if(current!==previous) {previous=current;requestId=newRequestId();}
    return {...payload,requestId};
  };
}
function pagedTable(info, content, state, config) {
  info.setAttribute('aria-live','polite');
  let request=0, timer;
  const pages = pageLinks(step => { state.page += step; load(); });
  async function load() {
    if (!content.isConnected) return;
    const current=++request;
    info.textContent=config.loading;
    pages.update(state.page, false, true);
    try {
      const data=await api(config.url());
      if(current!==request || !content.isConnected) return;
      const {page, hasNext}=data;
      const rows=data[config.rowKey];
      if(!rows.length && page>1){state.page=1;return load();}
      info.textContent='Trang '+page+' · '+rows.length+' '+config.unit;
      state.page=page;
      config.showCounts?.(data.counts);
      pages.element.hidden=config.hideSinglePage && page===1 && !hasNext;
      pages.update(page, hasNext);
      content.replaceChildren(rows.length ? grid(config.headers, rows.map(config.toRow)) :
        el('p',config.empty,'empty-table muted'), pages.element);
    } catch(ex) {
      if(current!==request || !content.isConnected) return;
      info.textContent='';
      config.showCounts?.();
      content.replaceChildren(el('p',ex.message,'error'),small('Thử lại',load));
    }
  }
  function setFilter(key, value, delay = 0) {
    state[key]=value.trim();state.page=1;request++;
    pages.update(1, false, true);
    clearTimeout(timer);
    timer=setTimeout(load,delay);
  }
  return {load, setFilter};
}
function filteredGrid(section,label,groupKey,options,headers,toRow) {
  if(!tableFilters.has(section)) tableFilters.set(section,{name:'',email:'',group:'',active:'',page:1});
  const state=tableFilters.get(section);
  const controls=box('queue-filters',input(label,'name','search',state.name,false,{maxLength:100}),
    select(options[0][1],groupKey,options,state.group),
    select('Trạng thái','active',[['','Tất cả trạng thái'],['1','Đang bật'],['0','Đã tắt']],state.active));
  if(section==='people') controls.append(input('Email','email','search',state.email,false,{maxLength:254}));
  const info=el('p',null,'queue-summary'), content=box('stack');
  const table=pagedTable(info, content, state, {
    url: () => 'manage?'+new URLSearchParams({section,view:'page',name:state.name,email:state.email,
      [groupKey]:state.group,active:state.active,page:state.page}),
    headers, toRow, rowKey:'rows', unit:'kết quả', loading:'Đang tải…',
    empty:'Không có kết quả phù hợp.', hideSinglePage:true
  });
  controls.addEventListener('input',({target})=>{
    table.setFilter(target.name===groupKey?'group':target.name,target.value,target.type==='search'?200:0);
  });
  queueMicrotask(table.load);
  return box('stack',controls,info,content);
}
function updateForm(title,entity,row,fields) {
  const withRequestId=retryable();
  open(title,form(fields,'Lưu',async(data,element)=>{
    if(element.elements.active)data.active=element.elements.active.checked;
    if(data.is_beverage==='auto') delete data.is_beverage;
    else if(data.is_beverage!==undefined) data.is_beverage=data.is_beverage==='1';
    const payload={...data,entity,id:row?.id??0};
    await saveAndRefresh('manage',entity==='move'?withRequestId(payload):payload);
    notice('Đã lưu thay đổi.');
  }));
}
function localInput(value) {
  if(!value)return '';
  return new Date(new Date(value+'Z').getTime()+7*3600000).toISOString().slice(0,16);
}
function text(label,key,row,required=true) {return input(label,key,'text',row?.[key]??'',required);}
function number(label,key,row,fallback=1,min=1,max=2147483647) {return input(label,key,'number',row?.[key]??fallback,true,{min,max,step:1});}
function enabled(row) {return input('Đang bật','active','checkbox',row?.active??true,false);}

function queue() {
  const byStatus=select('Trạng thái','status',[['','Tất cả trạng thái'],...Object.entries(statuses)],queueFilter.status);
  const byChannel=select('Kênh đặt','channel',[['','Tất cả kênh'],...Object.entries(channels)],queueFilter.channel);
  const search=el('label',null,'search'), field=el('input');
  Object.assign(field,{name:'search',type:'search',placeholder:'Mã đơn, tên hoặc SĐT',value:queueFilter.search,maxLength:100});
  field.setAttribute('aria-label','Tìm đơn');
  search.append(field);
  const creator=select('Người lập','view',[['','Tất cả đơn'],['mine','Đơn do tôi tạo']],queueFilter.view);
  for(const control of [byStatus,byChannel,creator]) control.classList.add('queue-filter');
  const filters=box('queue-filters',byStatus,byChannel,search,creator);

  const summary=el('div',null,'queue-summary'), pageInfo=el('p',null,'muted');
  const list=el('div',null,'stack');
  const table=pagedTable(pageInfo, list, queueFilter, {
    url: () => 'queue?'+new URLSearchParams(queueFilter), rowKey:'orders', unit:'đơn',
    loading:'Đang tải đơn…', empty:'Không có đơn phù hợp.',
    headers:['Đơn','Kênh','Giờ nhận / tạo','Khách','Tiến độ','Thanh toán','Tổng',''],
    toRow:o=>['#'+o.id,channels[o.channel]+(o.table_name?' · '+o.table_name:''),
        date(o.starts_at||o.created_at),o.customer_name??'—',status(o.status),o.invoice?'Đã thu':o.amount_received>0?'Thu một phần':'Chưa thu',
        money(o.total),small('Chi tiết',()=>queueDetail(o))],
    showCounts(counts) {
      if (!counts) { summary.replaceChildren(); return; }
      const totals=new Map(counts.map(row=>[row.status,row.total]));
      summary.replaceChildren(...['pending','preparing','ready'].map(key=>el('span',statuses[key]+': '+(totals.get(key)??0))));
    }
  });
  filters.addEventListener('input',({target})=>table.setFilter(target.name,target.value,target===field?220:0));
  workspace.append(panel('Đơn hàng',actions(link('Lập đơn tại quầy','./?mode=counter','button'),
    small('Làm mới',render)),[summary,filters,pageInfo,list]));
  table.load();
}
function queueDetail(order) {
  const tools=el('div',null,'split');
  const pickup=order.channel==='pickup', next=nextStatus[order.status];
  if(next && (next!=='served' || !pickup || order.arrived_at))
    tools.append(form([],nextLabel[next],()=>saveAndRefresh('status',{id:order.id,status:next})));
  if(order.channel==='counter' && order.status==='pending' && (session.role==='manager' || session.id===order.staff_id))
    tools.append(link('Sửa món', './?mode=counter&edit='+order.id+'#menu','button secondary'));
  if(pickup && next && !order.arrived_at) tools.append(small('Khách đến nhận',()=>{
    open('Xác nhận khách đến · #'+order.id,form([input('Mã nhận món','code','text','',true,{maxLength:12})],
      'Xác nhận đúng mã',data=>saveAndRefresh('pickup-arrival',{...data,id:order.id})));
  }));
  if(order.status==='pending' || (order.status==='accepted' && session.role==='manager' && !order.amount_received))
    tools.append(button('Hủy đơn',()=>{
      open('Hủy đơn #'+order.id,form([input('Lý do hủy','reason','text','',true,{maxLength:240})],
        'Xác nhận hủy',data=>saveAndRefresh('status',{id:order.id,status:'cancelled',...data})));
    },'button danger'));
  if(pickup && next && session.role==='manager')tools.append(small('Xử lý đơn đặt trước',()=>{
    pickupResolution(order).catch(error=>open('Xử lý đơn #'+order.id,el('p',error.message,'error')));
  }));
  if(order.status==='served' && !order.invoice) {
    if(order.session_id && !order.checkout_at)
      tools.append(form([],'Khách yêu cầu tính tiền',()=>saveAndRefresh('checkout',{sessionId:order.session_id})));
    else tools.append(button('Xác nhận thanh toán',()=>paymentForm(order),'button secondary'));
  }
  if(order.invoice) tools.append(link('In hóa đơn','invoice.html?'+new URLSearchParams({id:order.id}),'button secondary'));
  const detail=orderView(order,true);
  const metadata=[date(order.created_at),'Người lập: '+(order.created_by_name??'Khách tự đặt')];
  metadata.push(...[order.customer_name,order.phone].filter(Boolean));
  detail.prepend(el('p',metadata.join(' · '),'muted'));
  if(order.status==='served' && !order.invoice && !order.amount_received)
    detail.append(el('p','Còn phải thu '+money(order.balance_due),'notice'));
  open('Đơn #'+order.id,detail,tools);
}

function paymentForm(order) {
  const withRequestId=retryable();
  const methods=[['cash','Tiền mặt'],['transfer','Chuyển khoản']].filter(([key])=>!order.payment_method||key===order.payment_method);
  const method=select('Phương thức','method',methods,methods[0][0]);
  const reference=input('Mã giao dịch ngân hàng đã đối chiếu','bankReference','text','',false,{maxLength:80});
  const received=input('Số tiền khách đưa / đã nhận (đ)','amount','number',order.balance_due,true,{min:1,max:2147483647,step:1});
  const change=el('p',null,'muted');
  const f=form([method,received,reference,change],'Ghi thực thu',async data=>{
    const given=Number(data.amount), cash=data.method==='cash';
    const payload={id:order.id,method:data.method,amount:cash?Math.min(given,order.balance_due):given};
    if(!cash) payload.bankReference=data.bankReference;
    const result=await saveAndRefresh('payment',withRequestId(payload));
    notice(result.remaining>0?'Đã ghi nhận tiền. Còn phải thu '+money(result.remaining):'Đã lập hóa đơn.');
  });
  function update() {
    const transfer=f.elements.method.value==='transfer';
    reference.hidden=!transfer;
    f.elements.bankReference.required=transfer;
    f.elements.bankReference.disabled=!transfer;
    const surplus=Math.max(0,Number(f.elements.amount.value)-order.balance_due);
    change.textContent=surplus?(transfer?'Chuyển thừa cần được đối soát trước khi ghi.':'Tiền trả lại '+money(surplus)):'';
  }
  f.addEventListener('input',update);update();
  open('Thanh toán đơn #'+order.id,el('strong','Còn phải thu '+money(order.balance_due)),f);
}

async function pickupResolution(order) {
  const brewed=['preparing','ready'].includes(order.status);
  const fields=[select('Cách xử lý','kind',[['cancelled','Khách hủy'],['no_show','Khách không đến']]),
    input('Lý do','reason','text','',true,{maxLength:240})];
  if(brewed) {
    const {ingredients}=await api('manage?section=ingredients');
    if(!ingredients.length) throw new Error('Cần khai báo nguyên liệu trong Kho trước khi ghi hao hụt.');
    const lines=el('div',null,'stack');
    const options=ingredients.map(x=>[x.id,x.name+' ('+x.unit+')']);
    function addLine() {
      if(lines.childElementCount===30) return;
      const pair=box('pair',select('Nguyên liệu','ingredient',options),
        input('Lượng đã hao hụt','quantity','number','',true,{min:0.001,max:1000000,step:0.001}));
      if(lines.childElementCount) pair.append(small('Bỏ dòng',()=>pair.remove()));
      lines.append(pair);
    }
    addLine();
    fields.push(el('p','Ghi nguyên liệu thực tế đã dùng. Kiểm tra phiếu kho trước khi ghi xuất.','muted'),lines,small('Thêm nguyên liệu',addLine));
  }
  open('Xử lý đơn đặt trước #'+order.id,form(fields,'Lưu xử lý',async(data,element,values)=>{
    const quantities=values.getAll('quantity');
    const waste=values.getAll('ingredient').map((id,i)=>({ingredientId:Number(id),quantity:quantities[i]}));
    if(new Set(waste.map(x=>x.ingredientId)).size!==waste.length)throw new Error('Gộp lượng trùng nguyên liệu vào một dòng.');
    await saveAndRefresh('pickup-resolution',{id:order.id,kind:data.kind,reason:data.reason,waste});
  }));
}

function kitchen() {
  const info=el('p',null,'muted'), list=el('div',null,'kitchen-list'), error=el('p',null,'error');
  const pages = pageLinks(step => refresh(page + step));
  let page=1, hasNext=false, loading=false, changing=false, fingerprint;
  function lock() {
    pages.update(page, hasNext, loading || changing);
  }
  async function refresh(target=page) {
    if(loading||changing||!list.isConnected||document.hidden) return;
    loading=true;lock();
    if(!fingerprint) info.textContent='Đang tải đơn pha chế…';
    try {
      let batch=await api('kitchen?'+new URLSearchParams({page:target}));
      if(!batch.orders.length&&target>1) batch=await api('kitchen?page=1');
      if(!list.isConnected) return;
      ({page,hasNext}=batch);
      error.textContent='';
      const key=JSON.stringify(batch.orders);
      if(key!==fingerprint) {
        fingerprint=key;
        list.replaceChildren(...(batch.orders.length?batch.orders.map(ticket):[el('p','Chưa có món cần pha.','empty-table muted')]));
      }
      info.textContent='Trang '+page+' · '+batch.orders.length+' đơn';
    } catch(ex) {
      if(list.isConnected) {error.textContent=ex.message;if(!fingerprint)info.textContent='';}
    } finally {
      loading=false;lock();
    }
  }
  function ticket(order) {
    const card=el('article',null,'kitchen-ticket stack');
    const head=box('split',el('h3','Đơn #'+order.id),status(order.status));
    const destination=[channels[order.channel],order.table_name,order.starts_at?'Giờ nhận '+date(order.starts_at):null].filter(Boolean).join(' · ');
    const next=nextStatus[order.status];
    card.append(head,el('p',destination,'muted'),el('p','Tạo lúc '+date(order.created_at),'muted'),orderItems(order,false),
      form([],nextLabel[next],async()=>{
        if(changing) return;
        if(loading) throw new Error('Đang cập nhật danh sách. Vui lòng thử lại.');
        changing=true;lock();
        const buttons=[...list.querySelectorAll('button:not(:disabled)')];
        buttons.forEach(button=>button.disabled=true);
        try {await api('status',{id:order.id,status:next});}
        finally {changing=false;buttons.forEach(button=>button.disabled=false);lock();}
        await refresh();
      }));
    return card;
  }
  stopKitchen=pollVisible(refresh,()=>list.isConnected);
  workspace.append(panel('Đơn cần pha',small('Làm mới',()=>refresh()),[info,error,list,pages.element]));
  refresh();
}

function menu(data) {
  const categories=data.categories, catOptions=categories.map(x=>[x.id,x.name]);
  const catNames=new Map(catOptions);
  const category=row=>updateForm(row?'Sửa danh mục':'Thêm danh mục','category',row,[
    text('Tên danh mục','name',row),text('Mô tả','description',row,false),number('Thứ tự','sort_order',row,0,0,9999),enabled(row)]);
  const deleteCategory=row=>open('Xóa danh mục',el('p',`Xóa danh mục “${row.name}”?`),
    manageAction('Xóa danh mục',{entity:'category_delete',id:row.id},'Đã xóa danh mục.'));
  const product=row=>{
    const images=[...(data.images??[])];
    if(row?.image&&!images.includes(row.image)) images.push(row.image);
    return updateForm(row?'Sửa món':'Thêm món','product',row,[
      text('Tên món','name',row),select('Danh mục','category_id',catOptions,row?.category_id),
      select('Loại món','is_beverage',[['auto','Theo danh mục'],['1','Thức uống'],['0','Món ăn hoặc bánh']],
        row ? (row.is_beverage?'1':'0') : 'auto'),
      text('Mô tả','description',row,false),number('Giá bán (đ)','price',row,29000,1,1000000),
      select('Ảnh món','image',[['','Không chọn'],...images.map(x=>[x,x])],row?.image),
      text('Mức đường, cách nhau bằng dấu phẩy','sugar',row,false),
      text('Mức đá, cách nhau bằng dấu phẩy','ice',row,false),enabled(row)]);
  };
  const addProduct=button('Thêm món',()=>product());
  addProduct.disabled=!categories.length;
  workspace.append(box('stack',panel('Món đang quản lý',addProduct,[
    filteredGrid('menu','Tìm tên món','category',[['','Tất cả danh mục'],...catOptions],
      ['Món','Danh mục','Loại món','Đơn giá','Đường','Đá','Trạng thái',''],p=>[
        p.name,catNames.get(p.category_id),p.is_beverage?'Thức uống':'Món ăn hoặc bánh',money(p.price),p.sugar||'—',p.ice||'—',isActive(p),
        actions(small('Sửa',()=>product(p)),p.active&&small('Ngừng bán',()=>confirmDeactivate(p,'Ngừng bán','product_archive','Đã ngừng bán món.')))])]),
    tablePanel('Danh mục', ['Danh mục','Mô tả','Thứ tự','Trạng thái',''], categories.map(c=>[
      c.name,c.description,c.sort_order,isActive(c),actions(small('Sửa',()=>category(c)),small('Xóa',()=>deleteCategory(c)))]),
      button('Thêm danh mục',()=>category())),
    tablePanel('Lịch sử đổi giá gần đây', ['Thời điểm','Món','Giá cũ','Giá mới','Người đổi'], (data.priceChanges??[]).map(row=>[
      date(row.occurred_at),row.name,money(row.old_price),money(row.new_price),row.actor_name]))));
}
function tables(data) {
  const edit=row=>updateForm(row?'Sửa bàn':'Thêm bàn','table',row,[text('Tên bàn','name',row),enabled(row)]);
  const change=(row,closing)=>{
    const label=closing?'Đóng phiên':'Mở phiên';
    const payload={entity:closing?'session_close':'session_open',id:row.id,sessionId:row.session_id,requestId:newRequestId()};
    open(label+': '+row.name,manageAction(label,payload,closing?'Đã đóng phiên.':'Đã mở phiên phục vụ.'));
  };
  workspace.append(tablePanel('Danh sách bàn', ['Bàn','Trạng thái','Phiên phục vụ','Đơn',''], data.tables.map(row=>[
      row.name,isActive(row),row.session_id?'#'+row.session_id+' · '+date(row.opened_at):'Chưa mở',
      row.session_id?row.order_count+' đơn · '+row.unfinished+' chưa hoàn tất':'',
      actions(small('Sửa',()=>edit(row)),row.active && !row.session_id && small('Mở phiên',()=>change(row,false)),
        row.session_id && small('Mã QR',()=>showQr(row)),row.session_id && small('Đóng phiên',()=>change(row,true)))
    ]), button('Thêm bàn',()=>edit())));
}
function showQr(row) {
  const base=new URL('./',location.href), value=input('Địa chỉ cửa hàng','base','url',base.href);
  const image=el('img',null,'qr'), output=link('Mở thực đơn của bàn','#','button secondary'), qrLink=link('Mở ảnh QR','#','button secondary');
  image.alt='Mã QR '+row.name;
  const feedback=el('p',null,'error'), inputField=value.querySelector('input'), links=actions(output,qrLink);
  feedback.setAttribute('role','status');feedback.hidden=true;
  function clearPreview(message) {
    image.hidden=true;links.hidden=true;
    image.removeAttribute('src');output.removeAttribute('href');qrLink.removeAttribute('href');
    feedback.textContent=message;feedback.hidden=!message;
  }
  image.addEventListener('load',()=>{if(image.hasAttribute('src')){image.hidden=false;links.hidden=false;}});
  image.addEventListener('error',()=>{if(image.hasAttribute('src'))clearPreview('Không tải được mã QR. Kiểm tra địa chỉ rồi thử lại.');});
  function refresh() {
    clearPreview('');
    try {
      const site=new URL(inputField.value.trim());
      if(!['http:','https:'].includes(site.protocol)||site.username||site.password||site.search||site.hash)throw new Error();
      site.pathname=site.pathname.replace(/\/+$/,'')+'/';
      const requestUrl='api/qr?'+new URLSearchParams({code:row.token,base:site.href});
      qrLink.href=requestUrl;site.searchParams.set('table',row.token);output.href=site.href;
      image.src=requestUrl;
    } catch {clearPreview('Nhập địa chỉ cửa hàng dạng HTTP hoặc HTTPS, không kèm tham số.');}
  }
  inputField.addEventListener('input',()=>clearPreview(''));
  const replaceQr=manageAction('Xác nhận cấp lại',{entity:'rotate',id:row.id,sessionId:row.session_id},'Đã đổi mã QR của bàn.');
  const content=box('stack',value,small('Cập nhật mã QR',refresh),feedback,image,links,button('Cấp lại mã QR',()=>{
    open('Cấp lại mã QR: '+row.name,el('p','Mã QR cũ của bàn sẽ không còn dùng được.','notice'),replaceQr,
      button('Quay lại',()=>open(row.name,content),'button secondary'));
  },'button danger'));
  open(row.name,content);
  refresh();
}
function slots(data) {
  const edit=row=>updateForm(row?'Sửa khung giờ':'Mở khung giờ','slot',row,[
    ...(row?[]:[input('Giờ nhận','starts_at','datetime-local','',true,{min:localInput(new Date().toISOString().slice(0,19))})]),
    number('Số đơn tối đa','capacity',row,8,1,200),number('Phút chờ sau giờ nhận','grace_minutes',row,30,5,180),enabled(row)]);
  workspace.append(tablePanel('Khung giờ nhận món', ['Giờ nhận','Giới hạn','Phút chờ','Trạng thái',''], data.slots.map(row=>[
    date(row.starts_at),row.capacity,row.grace_minutes,row.expired ? el('span','Đã qua giờ','status cancelled') : isActive(row),small('Sửa',()=>edit(row))]),
    button('Mở khung giờ',()=>edit())));
}
function people(data) {
  const edit=row=>{
    const fields=[text('Họ và tên','name',row),enabled(row)];
    if(!row) fields.unshift(input('Tên đăng nhập','login'));
    fields.push(input('Email','email','email',row?.email??'',false,{maxLength:254}));
    if(row?.role==='customer') fields.push(input('Số điện thoại','phone','tel',row.phone??'',Boolean(row.phone),
      {autocomplete:'tel',inputMode:'numeric',maxLength:15,pattern:'[0-9]{9,15}',title:'Nhập từ 9 đến 15 chữ số'}));
    fields.push(input(row?'Mật khẩu mới':'Mật khẩu','password','password','',!row,{minLength:8,maxLength:128,autocomplete:'new-password'}));
    updateForm(row?'Sửa tài khoản':'Thêm nhân viên','account',row,fields);
  };
  const reset=row=>open('Cấp mật khẩu tạm thời',el('p','Gửi mật khẩu đến '+row.email+' và yêu cầu đổi ở lần đăng nhập tiếp theo.','muted'),
    form([],'Gửi mật khẩu',async()=>{
      await api('manage',{entity:'password_reset',id:row.id});editor.close();notice('Máy chủ email đã nhận thư để chuyển tiếp.');
    }));
  const staff=data.staffForShift;
  const shift=()=>updateForm('Phân công ca','shift',null,[
    select('Nhân viên','staff_id',staff.map(x=>[x.id,x.name])),
    input('Bắt đầu','starts_at','datetime-local',localInput(new Date().toISOString().slice(0,19))),input('Kết thúc','ends_at','datetime-local')]);
  workspace.append(box('stack',panel('Tài khoản',button('Thêm nhân viên',()=>edit()),[
    filteredGrid('people','Tìm họ tên hoặc tên đăng nhập','role',
      [['','Tất cả vai trò'],['staff','Nhân viên'],['customer','Khách hàng']],
      ['Họ tên','Đăng nhập','Email','Số điện thoại','Vai trò','Trạng thái',''],x=>[
        x.name,x.login,x.email??'—',x.phone??'—',x.role==='staff'?'Nhân viên':'Khách hàng',isActive(x),
        actions(small('Sửa',()=>edit(x)),x.active&&x.email?.trim()&&small('Cấp lại mật khẩu',()=>reset(x)),
          x.active&&small('Khóa tài khoản',()=>confirmDeactivate(x,'Khóa tài khoản','account_disable','Đã khóa tài khoản.')))])]),
    tablePanel('Ca làm', ['Nhân viên','Bắt đầu','Kết thúc'], data.shifts.map(x=>[x.name,date(x.starts_at),date(x.ends_at)]),
      staff.length ? button('Phân công ca',shift) : null)));
}
function stock(data) {
  const edit=row=>updateForm(row?'Sửa nguyên liệu':'Thêm nguyên liệu','ingredient',row,[
    text('Tên nguyên liệu','name',row),text('Đơn vị','unit',row)]);
  const kinds={in:'Nhập kho',out:'Xuất kho',adjust:'Điều chỉnh'};
  const move=()=>updateForm('Ghi phiếu kho','move',null,[
    select('Nguyên liệu','ingredient_id',data.ingredients.map(x=>[x.id,x.name])),
    select('Loại phiếu','kind',Object.entries(kinds)),input('Số lượng','quantity'),
    input('Diễn giải','note')]);
  workspace.append(box('stack',tablePanel('Tồn nguyên liệu', ['Nguyên liệu','Tồn hiện tại','Đơn vị',''], data.ingredients.map(x=>[
      x.name,Number(x.stock).toLocaleString('vi-VN'),x.unit,small('Sửa',()=>edit(x))]),
      actions(button('Thêm nguyên liệu',()=>edit()),data.ingredients.length && button('Ghi phiếu',move,'button secondary'))),
    tablePanel('Phiếu kho gần đây', ['Thời gian','Loại phiếu','Nguyên liệu','Biến động','Diễn giải','Người ghi'],
      data.moves.map(x=>[date(x.created_at),kinds[x.kind],x.name,x.quantity+' '+x.unit,x.note,x.staff_name])),
    tablePanel('Hao hụt đơn đặt trước', ['Đơn','Thời điểm','Nguyên liệu','Lượng','Xử lý','Người ghi'],
      data.pickupWaste.map(x=>['#'+x.order_id,date(x.occurred_at),x.name,x.quantity+' '+x.unit,
        x.kind==='no_show'?'Không đến nhận':'Khách hủy',x.staff_name]))));
}
function revenueTooltip(chart,plot,columns) {
  const dateLabel=el('strong'), amount=el('strong');
  const tip=box('revenue-tooltip',dateLabel,box('revenue-tooltip-row',el('span','Thực thu','revenue-tooltip-key'),amount));
  tip.hidden=true;
  tip.setAttribute('aria-hidden','true');
  chart.append(tip);
  let active=null;

  function selectDay(day=null) {
    if(day===active) return;
    active?.classList.remove('is-active');
    active=day;
    tip.hidden=!day;
    if(!day) return;
    day.classList.add('is-active');
    dateLabel.textContent=day.dataset.date;
    amount.textContent=money(Number(day.dataset.total));
    position();
  }
  function position() {
    if(!active) return;
    const chartBox=chart.getBoundingClientRect(), plotBox=plot.getBoundingClientRect();
    const bar=active.querySelector('.revenue-column').getBoundingClientRect();
    if(bar.right<=plotBox.left||bar.left>=plotBox.right) { selectDay(); return; }
    const center=Math.max(plotBox.left,Math.min((bar.left+bar.right)/2,plotBox.right))-chartBox.left;
    const left=Math.max(8,Math.min(center-tip.offsetWidth/2,chartBox.width-tip.offsetWidth-8));
    const above=bar.top-chartBox.top-tip.offsetHeight-10;
    const top=above>=8?above:bar.top-chartBox.top+10;
    tip.style.left=left+'px';
    tip.style.top=Math.min(top,chartBox.height-tip.offsetHeight-8)+'px';
  }
  columns.addEventListener('pointerover',event=>{
    if(event.pointerType!=='touch') selectDay(event.target.closest('.revenue-day'));
  });
  chart.addEventListener('pointerleave',event=>{if(event.pointerType!=='touch') selectDay();});
  chart.addEventListener('click',event=>{
    if(!tip.contains(event.target)) selectDay(event.target.closest('.revenue-day'));
  });
  columns.addEventListener('focusin',({target})=>{
    columns.querySelector('[tabindex="0"]').tabIndex=-1;
    target.tabIndex=0;
    if(target.matches(':focus-visible')) selectDay(target);
  });
  columns.addEventListener('focusout',event=>{if(!columns.contains(event.relatedTarget)) selectDay();});
  columns.addEventListener('keydown',event=>{
    if(event.key==='Escape') { selectDay(); return; }
    const next=event.key==='ArrowLeft'?event.target.previousElementSibling:
      event.key==='ArrowRight'?event.target.nextElementSibling:null;
    if(next) { event.preventDefault(); next.focus(); }
  });
  plot.addEventListener('scroll',position);
}
function revenueChart(days,start,end) {
  const totals=new Map(days.map(row=>[row.paid_date,row.total]));
  const peak=Math.max(4,...totals.values());
  const unit=10**Math.floor(Math.log10(peak/4));
  const step=Math.ceil(peak/(4*unit))*unit;
  const ceiling=4*step;
  const axis=el('div',null,'revenue-axis');
  const formatTick=new Intl.NumberFormat('vi-VN',{notation:'compact',style:'currency',currency:'VND',maximumFractionDigits:1});
  for(let line=0;line<=4;line++) {
    const tick=el('span',formatTick.format(ceiling-line*step));
    tick.style.top=(line*25)+'%';
    axis.append(tick);
  }
  const columns=el('div',null,'revenue-columns');
  const last=Date.parse(end+'T00:00:00Z');
  for(let day=Date.parse(start+'T00:00:00Z');day<=last;day+=86400000) {
    const date=new Date(day).toISOString().slice(0,10);
    const total=totals.get(date)??0;
    const label=date.slice(8,10)+'/'+date.slice(5,7);
    const bar=el('span',null,'revenue-column');
    bar.style.height=(100*total/ceiling)+'%';
    const slot=el('span',null,'revenue-slot');
    slot.append(bar);
    const column=el('button',null,'revenue-day');
    column.type='button';
    column.tabIndex=columns.childElementCount?-1:0;
    column.append(slot,el('span',label,'revenue-date'));
    column.dataset.date=label+'/'+date.slice(0,4);
    column.dataset.total=total;
    column.setAttribute('aria-label',column.dataset.date+' · Thực thu '+money(total));
    columns.append(column);
  }
  const plot=box('revenue-scroll',columns);
  const chart=box('revenue-chart',axis,plot);
  chart.setAttribute('role','group');
  chart.setAttribute('aria-label','Biểu đồ cột đứng theo ngày. Dùng phím mũi tên để xem từng ngày.');
  revenueTooltip(chart,plot,columns);
  return chart;
}
function revenueOverview(data) {
  const {received_total,invoice_count,sold_quantity}=data;
  const stats=[
    ['metric-wallet','Tổng doanh thu',money(received_total),'Tiền thực thu trong khoảng đã chọn.'],
    ['metric-receipt','Hóa đơn đã thanh toán',invoice_count.toLocaleString('vi-VN')],
    ['metric-coffee','Sản phẩm đã bán',sold_quantity.toLocaleString('vi-VN'),'Tổng số lượng món trên các hóa đơn đã thanh toán.']
  ];
  const totals=el('dl',null,'report-totals');
  for(const [symbol,label,value,description] of stats) {
    const term=el('dt',null,'report-stat-label');
    term.append(box('report-stat-icon',icon(symbol)),el('span',label));
    const card=box('report-stat',term,el('dd',value));
    if(description) card.title=description;
    totals.append(card);
  }
  return box('report-overview',el('h3','Tổng quan doanh thu'),totals);
}
function report() {
  const today=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Ho_Chi_Minh'}).format(new Date());
  const result=el('div',null,'stack');
  async function load({start,end}) {
    const loading=el('p','Đang tải báo cáo…','muted');
    result.replaceChildren(loading);
    try {
      const data=await api('report?'+new URLSearchParams({start,end,view:'detail'}));
      if(!loading.isConnected) return;
      const {days,products}=data;
      const summary=revenueOverview(data);
      if(!days.length) {
        const empty=el('p','Không có hóa đơn đã thanh toán trong khoảng ngày này.','empty-table muted');
        empty.setAttribute('role','status');
        result.replaceChildren(summary,empty);
        return;
      }
      result.replaceChildren(summary, panel('Biểu đồ thực thu theo ngày', null, [revenueChart(days,start,end)]),
        tablePanel('5 thức uống bán chạy', ['Thức uống','Số lượng','Tiền món'], products.map(row => [row.product_name,row.quantity,money(row.total)])));
    } catch(ex) {
      if(loading.isConnected) result.replaceChildren(el('p',ex.message,'error'));
    }
  }
  const filters=box('pair',input('Từ ngày','start','date',today),input('Đến ngày','end','date',today));
  const f=form([filters],'Xem báo cáo',load);
  workspace.append(panel('Doanh thu theo ngày thanh toán',null,[f,result]));
  load({start:today,end:today});
}
async function render() {
  stopKitchen();stopKitchen=()=>{};
  const id=++loadId, selected=tab;
  $('workspace-title').textContent=sections[selected];
  notice();workspace.replaceChildren(el('p','Đang tải…','muted'));
  for(const button of $('sections').children)button.setAttribute('aria-pressed',String(button.dataset.tab===selected));
  try {
    const data=['report','queue','kitchen'].includes(selected)?null:
      await api('manage?section='+encodeURIComponent(selected)+(['menu','people','stock'].includes(selected)?'&view=meta':''));
    if(id!==loadId)return;
    workspace.replaceChildren();
    ({queue,kitchen,menu,tables,slots,people,stock,report})[selected](data); //goi report
  } catch(ex) {if(id===loadId) {workspace.replaceChildren(small('Thử lại',render));notice(ex.message,true);}}
}
async function init() {
  try {session=await api('session');}
  catch(ex) {notice(ex.message,true);workspace.replaceChildren(small('Thử lại',init));return;}
  const allowed=['staff','manager'].includes(session.role);
  $('sign-out').hidden=session.role==='guest';
  $('change-password').hidden=!allowed;
  $('ops-sidebar').hidden=!allowed;
  if(!allowed) {
    $('workspace-title').textContent='Đăng nhập vận hành';
    const login=form([input('Tên đăng nhập hoặc email','login'),input('Mật khẩu','password','password')],'Đăng nhập',async data=>{
      await api('login',data);await init();
    });
    login.elements.login.autocomplete='username';
    login.elements.password.autocomplete='current-password';
    login.classList.add('login-box');
    workspace.replaceChildren(login);
    notice(session.role==='customer'?'Khu vận hành dành cho nhân viên và quản lý.':'');
    return;
  }
  $('role-label').textContent=(session.role==='manager'?'QUẢN LÝ':'NHÂN VIÊN')+' · '+session.name;
  if(session.password_change_required) {
    $('ops-sidebar').hidden=true;
    $('workspace-title').textContent='Đổi mật khẩu tạm thời';
    workspace.replaceChildren(button('Đổi mật khẩu',()=>$('change-password').click()));
    $('change-password').click();
    return;
  }
  const available=session.role==='manager'?Object.entries(sections):Object.entries(sections).filter(([id])=>['queue','kitchen'].includes(id));
  $('sections').replaceChildren(...available.map(([id,label])=>{
    const b=button(label,()=>{tab=id;render();},'ops-nav-item');b.dataset.tab=id;return b; // goi ham render
  }));
  tab=session.role==='manager'&&new URLSearchParams(location.search).get('section')==='menu'?'menu':'queue';
  await render();
}
$('editor-close').addEventListener('click',()=>editor.close());
$('change-password').addEventListener('click',()=>{
  open('Đổi mật khẩu',changePasswordForm(async()=>{
    editor.close();
    if(session.password_change_required) await init();
    notice('Đã đổi mật khẩu.');
  }));
});
$('sign-out').addEventListener('click',async({currentTarget})=>{
  currentTarget.disabled=true;
  try {
    await api('logout',{});
    location.replace('./#menu');
  } catch(ex) {
    currentTarget.disabled=false;
    notice(ex.message,true);
  }
});
init();
