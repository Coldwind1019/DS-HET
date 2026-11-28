(function(){
  if (window.__lens) return "ok";
  var SEL = 'a,button,input,select,textarea,[role=button],[role=link],[onclick],[contenteditable=true]';
  function visible(el){
    var r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return false;
    var cs = getComputedStyle(el);
    if (cs.visibility === 'hidden' || cs.display === 'none' || cs.opacity === '0') return false;
    return true;
  }
  function label(el){
    var t = (el.innerText || el.value || el.getAttribute('aria-label') || el.title || el.placeholder || '').trim();
    return t.slice(0, 80);
  }
  window.__lens = {
    collect: function(){
      var nodes = [].slice.call(document.querySelectorAll(SEL));
      var out = [], i = 0;
      for (var n = 0; n < nodes.length && out.length < 120; n++) {
        var el = nodes[n];
        if (!visible(el)) continue;
        var ref = 'e' + (++i);
        el.setAttribute('data-lens-ref', ref);
        var r = el.getBoundingClientRect();
        out.push({
          ref: ref,
          tag: el.tagName.toLowerCase(),
          type: el.type || '',
          text: label(el),
          href: el.href || '',
          value: (el.value !== undefined ? String(el.value) : '').slice(0, 200),
          rect: [Math.round(r.left), Math.round(r.top), Math.round(r.width), Math.round(r.height)]
        });
      }
      return JSON.stringify({
        url: location.href,
        title: document.title,
        elements: out,
        text: (document.body ? document.body.innerText : '').slice(0, 3000)
      });
    },
    act: function(ref, action, value){
      var el = ref ? document.querySelector('[data-lens-ref="' + ref + '"]') : null;
      try {
        if (action === 'click') {
          if (!el) return JSON.stringify({ok:false,error:'ref not found'});
          el.scrollIntoView({block:'center'});
          el.click();
          return JSON.stringify({ok:true});
        }
        if (action === 'fill') {
          if (!el) return JSON.stringify({ok:false,error:'ref not found'});
          el.focus();
          if ('value' in el) {
            el.value = value;
            el.dispatchEvent(new Event('input', {bubbles:true}));
            el.dispatchEvent(new Event('change', {bubbles:true}));
          } else {
            el.innerText = value;
            el.dispatchEvent(new InputEvent('input', {bubbles:true}));
          }
          return JSON.stringify({ok:true, value: String(el.value !== undefined ? el.value : el.innerText).slice(0,200)});
        }
        if (action === 'scroll') {
          var dy = value ? parseInt(value, 10) : 600;
          window.scrollBy(0, dy);
          return JSON.stringify({ok:true, y: window.scrollY});
        }
        if (action === 'text') {
          return JSON.stringify({ok:true, text:(document.body?document.body.innerText:'').slice(0,8000)});
        }
        if (action === 'submit') {
          var form = el ? el.closest('form') : null;
          if (form) { form.submit(); return JSON.stringify({ok:true}); }
          return JSON.stringify({ok:false,error:'no form'});
        }
        return JSON.stringify({ok:false,error:'unknown action'});
      } catch (e) {
        return JSON.stringify({ok:false,error:String(e)});
      }
    }
  };
  return "ok";
})();
