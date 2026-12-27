'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/supla_sterownia.html', 'utf8');
const code = html.split('<script>')[1].split('</script>')[0];

const elements = new Map(), storage = new Map();
class Element {
    constructor() { this.style = {}; this.children = []; this.value = ''; }
    set id(id) { elements.set(id, this); }
    set textContent(text) { this.text = text; this.children = []; }
    get textContent() { return this.text || ''; }
    setAttribute() {}
    addEventListener(name, fn) { this['on'+name] = fn; }
    appendChild(child) { this.children.push(child); }
    insertAdjacentHTML(_, source) {
        const input = source.match(/id="([^"]+)" type="range".* value="([^"]+)"/);
        get(input[1]).value = input[2];
    }
}
function get(id) {
    if (!elements.has(id)) elements.set(id, new Element());
    return elements.get(id);
}
const presets = [7,11,15].map(p=>({dataset:{p}}));
const context = {window:{},setInterval(){},
    document:{
        getElementById:get, createElement:()=>new Element(),
        querySelectorAll: selector => selector === '[data-p]' ? presets : []
    },
    localStorage:{
        getItem:key=>storage.get(key),
        setItem:(key,val)=>storage.set(key,val)
    }
};
vm.createContext(context);
vm.runInContext(code,context);
const result=id=>get(id).textContent;
assert.equal(result('kr'), '32,1°C');
assert.equal(result('kp'), '6,84 kW');
const fresh={scope:'https://test.invalid', at:Date.now(), channels:[
    {id:6, name:'Zasilanie <test>', online:true, temp:38.2},
    {id:8, name:'Powrót', online:false, temp:30}
]};
const update = x=>context.window.edhomeSterowniaSnapshot(JSON.stringify(x));
update(fresh);
assert.equal(get('sensorRows').children.length, 8);
assert.equal(get('sel-hp-out').children[1].textContent, 'Zasilanie <test> (#6)');
get('sel-hp-out').value='6';
get('sel-hp-out').onchange();
assert.match(result('read-hp-out'), /Czujnik: 38,2°C.*Δ: \+1,2°C/);
assert.equal(result('ks'), '38,2°C');
assert.equal(result('kr'), '—');
assert.equal(result('kp'), 'Brak pomiaru');
assert.equal(get('mixpipe').innerHTML, '');
assert.match(get('pipes').innerHTML, /stroke-dasharray="4 5"/);
get('sel-hp-in').value='8';
get('sel-hp-in').onchange();
assert.match(result('read-hp-in'), /offline.*Δ: —/);
get('hot').value='40';
get('hot').oninput();
assert.match(result('read-hp-out'), /Model: 40,0°C.*Δ: -1,8°C/);
update({...fresh,at:Date.now()-350000});
assert.match(result('read-hp-out'), /starszy odczyt.*Δ: —/);
assert.equal(result('ks'), '—');
update({...fresh,scope:'https://other.invalid'});
assert.equal(get('sel-hp-out').value,'');
update(fresh);
assert.equal(get('sel-hp-out').value,'6');
get('modeModel').onclick();
assert.equal(result('ks'), '40,0°C');
get('modeSensors').onclick();
assert.equal(result('ks'), '38,2°C');
get('modeModel').onclick();
presets[1].onclick();
assert.equal(result('middle'), 'Bilans 0 l/min');
presets[2].onclick();
assert.equal(result('ks'), '36,0°C');
get('b').value='0';get('c').value='0';get('b').oninput();
assert.equal(result('kp'), '0,00 kW');
assert.match(result('read-r1-out'),/Model: brak przepływu/);
console.log('Sterownia: bilans, 8 przypisań, aktualizacja różnicy, offline i izolacja serwera: PASS');
