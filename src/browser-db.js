/* Shared by the page and service worker. Documents and binary assets stay on-device. */
(() => {
  const databaseName='boards-browser-v1';
  let database;
  const requestResult=request=>new Promise((resolve,reject)=>{request.onsuccess=()=>resolve(request.result);request.onerror=()=>reject(request.error);});
  const validDocument=value=>value?.format===1&&typeof value.data==='string'&&typeof value.selected==='string';
  async function migrate(db){
    const current=await requestResult(db.transaction('state').objectStore('state').get('document'));
    if(current||!indexedDB.databases)return db;
    // Discover previous on-device libraries by schema, without retaining a product-specific identifier.
    const candidates=(await indexedDB.databases()).filter(entry=>entry.name!==databaseName&&entry.name?.endsWith('-browser-v1'));
    const copies=[];
    for(const entry of candidates){
      const previous=await requestResult(indexedDB.open(entry.name));
      try{
        if(!previous.objectStoreNames.contains('state')||!previous.objectStoreNames.contains('assets'))continue;
        const tx=previous.transaction(['state','assets']);
        const [document,keys,values]=await Promise.all([
          requestResult(tx.objectStore('state').get('document')),
          requestResult(tx.objectStore('assets').getAllKeys()),
          requestResult(tx.objectStore('assets').getAll())
        ]);
        if(validDocument(document))copies.push({document,keys,values});
      }finally{previous.close();}
    }
    if(!copies.length)return db;
    copies.sort((a,b)=>(b.document.revision||0)-(a.document.revision||0));
    await new Promise((resolve,reject)=>{
      const tx=db.transaction(['state','assets'],'readwrite');
      tx.oncomplete=resolve;tx.onerror=tx.onabort=()=>reject(tx.error||Error('Library migration failed'));
      tx.objectStore('state').put(copies[0].document,'document');
      for(const copy of copies)copy.keys.forEach((key,i)=>tx.objectStore('assets').put(copy.values[i],key));
    });
    // Prior databases remain a recovery copy; they are never used for new saves.
    return db;
  }
  function open() {
    return database ??= new Promise((resolve, reject) => {
      const request = indexedDB.open(databaseName, 1);
      request.onupgradeneeded = () => {
        request.result.createObjectStore('state');
        request.result.createObjectStore('assets');
      };
      request.onsuccess = () => migrate(request.result).then(resolve,reject);
      request.onerror = () => reject(request.error);
    });
  }
  async function transaction(stores, mode, operation) {
    const db = await open();
    return new Promise((resolve, reject) => {
      const tx = db.transaction(stores, mode);
      let result;
      tx.oncomplete = () => resolve(result);
      tx.onerror = tx.onabort = () => reject(tx.error || Error('Browser storage transaction failed'));
      operation(tx, value => { result = value; });
    });
  }
  const get = (store, key) => transaction([store], 'readonly', (tx, done) => {
    const request = tx.objectStore(store).get(key);
    request.onsuccess = () => done(request.result);
  });
  const put = (store, key, value) => transaction([store], 'readwrite', tx => tx.objectStore(store).put(value, key));
  globalThis.browserDB = {
    get, put,
    async save(document) {
      await transaction(['state'], 'readwrite', (tx) => {
        const store = tx.objectStore('state');
        const request = store.get('document');
        request.onsuccess = () => {
          if(request.result?.revision > document.revision) { tx.abort(); return; }
          store.put(document, 'document');
        };
      });
    },
    async assets() {
      return transaction(['assets'], 'readonly', (tx, done) => {
        const result = [];
        const request = tx.objectStore('assets').openCursor();
        request.onsuccess = () => {
          const cursor = request.result;
          if(!cursor) { done(result); return; }
          if(!String(cursor.key).includes('.part-')) result.push({id:cursor.key, blob:cursor.value});
          cursor.continue();
        };
      });
    },
    async complete(id) {
      if(await get('assets', id)) return;
      const parts=[];
      for(let n=1;;n++) { const part=await get('assets', id+'.part-'+n); if(!part) break; parts.push(part); }
      if(!parts.length) throw Error('Missing uploaded parts');
      await transaction(['assets'], 'readwrite', tx => {
        const store=tx.objectStore('assets');
        store.put(new Blob(parts,{type:parts[0].type}),id);
        parts.forEach((_,i)=>store.delete(id+'.part-'+(i+1)));
      });
    },
    async restore(document, assets) {
      await transaction(['state','assets'], 'readwrite', tx => {
        tx.objectStore('state').put(document,'document');
        // Keep old immutable assets available until the previous tab finishes unloading.
        for(const asset of assets) tx.objectStore('assets').put(asset.blob,asset.id);
      });
    }
  };
})();
