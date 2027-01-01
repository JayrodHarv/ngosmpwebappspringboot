// Shared interaction for server-rendered pages.
// Match the WCAG contrast calculation used for server-rendered pills.
function colorInk(hex) {
    const [r,g,b] = hex.slice(1).match(/../g).map(pair => {
        const c = parseInt(pair,16)/255;
        return c <= .04045 ? c/12.92 : ((c+.055)/1.055)**2.4;
    });
    return .2126*r+.7152*g+.0722*b > .179 ? '#000' : '#fff';
}

const localClock = new Intl.DateTimeFormat('en-US', {
    year:'numeric', month:'short', day:'numeric', hour:'numeric', minute:'2-digit', hour12:true
});
for (const time of document.querySelectorAll('time.utc[datetime]')) {
    const instant = new Date(time.dateTime);
    if (!Number.isNaN(instant.getTime())) {
        time.textContent = localClock.format(instant);
        time.title = localClock.resolvedOptions().timeZone;
    }
}

function setButtonIcon(button, icon, label) {
    button.title = label;
    button.setAttribute('aria-label', label);
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.classList.add('icon');
    svg.setAttribute('aria-hidden', 'true');
    const use = document.createElementNS(svg.namespaceURI, 'use');
    use.setAttribute('href', `/images/icons.svg#${icon}`);
    svg.append(use);
    button.replaceChildren(svg);
}

const current = new URL(location.href);
for (const link of document.querySelectorAll('.bar nav a')) {
    const target = new URL(link.href);
    if (target.pathname === current.pathname && target.searchParams.get('type') === current.searchParams.get('type')) {
        link.classList.add('active');
        link.setAttribute('aria-current', 'page');
    }
}

// Small, stable pixel portraits; never send member names to an avatar provider.
for (const avatar of document.querySelectorAll('[data-player]')) {
    const seed = Array.from(avatar.dataset.player).reduce((n, c) => (n * 31 + c.codePointAt(0)) >>> 0, 0);
    const tile = document.createElement('canvas');
    tile.width = tile.height = 10;
    const ctx = tile.getContext('2d');
    const palette = [`hsl(${seed % 360} 30% 78%)`, `hsl(${seed % 360} 30% 23%)`,
        ['#f3ba88', '#b87852', '#e8a779', '#89593f'][seed % 4], '#fff', '#302824'];
    const pixels = ['0011111100','0111111110','0111111110','0112122210','0122222210',
                    '0134224310','0122222210','0122442210','0012222100','0001111000'];
    pixels.forEach((line, y) => [...line].forEach((v, x) => {
        ctx.fillStyle = palette[v];
        ctx.fillRect(x, y, 1, 1);
    }));
    avatar.style.backgroundImage = `url(${tile.toDataURL()})`;
}

document.querySelector('#sort')?.addEventListener('change', e => e.target.form.requestSubmit());
document.querySelector('#world-filter')?.addEventListener('change', e => e.target.form.requestSubmit());
document.querySelector('.world-filters')?.addEventListener('change', () => {
    const type = document.querySelector('#world-type').value;
    const period = document.querySelector('#world-period')?.selectedOptions[0];
    for (const entry of document.querySelectorAll('.world-posts [data-kind]')) {
        const date = entry.dataset.date.slice(0,10);
        entry.hidden = Boolean((type && entry.dataset.kind !== type) ||
            (period?.value && (date < period.value || (period.dataset.end && date > period.dataset.end))));
    }
});

const visits = document.querySelector('#visits');
if (visits) {
    const add = document.querySelector('#add-visit');
    function renumber() {
        add.disabled = visits.children.length >= 100;
        [...visits.children].forEach((row, index) => {
            row.querySelector('button').disabled = visits.children.length === 1;
            for (const field of row.querySelectorAll('input')) {
                field.name = field.name.replace(/\[\d+]/, `[${index}]`);
            }
        });
    }
    add.onclick = () => {
        const row = visits.firstElementChild.cloneNode(true);
        for (const field of row.querySelectorAll('input')) {
            if (field.type === 'checkbox') field.checked = false;
            else field.value = '';
        }
        visits.append(row);
        renumber();
        row.querySelector('input').focus();
    };
    visits.onclick = e => {
        if (!e.target.matches('button')) return;
        e.target.closest('.visit').remove();
        renumber();
        visits.querySelector('input').dispatchEvent(new Event('input',{bubbles:true}));
    };
    renumber();
}
for (const form of document.querySelectorAll('.likes form')) {
    form.addEventListener('submit', async event => {
        event.preventDefault();
        const button = form.querySelector('button');
        if (button.disabled) return;
        const liked = button.value === 'true';
        const data = new FormData(form);
        data.set('liked', String(liked));
        data.set('inline', 'true');
        button.disabled = true;
        try {
            const response = await fetch(form.action, {method:'POST', body:data});
            if (!response.ok || response.redirected) throw new Error();
            const count = await response.json();
            const counter = form.parentElement.querySelector('.like-count');
            counter.textContent = count;
            counter.setAttribute('aria-label', `${count} ${count === 1 ? 'like' : 'likes'}`);
            button.value = String(!liked);
            button.setAttribute('aria-pressed', String(liked));
            button.title = liked ? 'Unlike' : 'Like';
            button.setAttribute('aria-label', button.title);
        } catch {
            window.alert('Could not update your like. Refresh the page and try again.');
        } finally {
            button.disabled = false;
        }
    });
}

for (const details of document.querySelectorAll('.remove-post, .comment-actions details, #ballot details')) {
    const summary = details.querySelector('summary');
    const icon = summary.querySelector('use').getAttribute('href').split('#')[1];
    const label = summary.title;
    details.addEventListener('toggle', () => setButtonIcon(summary, details.open ? 'x' : icon, details.open ? 'Cancel' : label));
}
for (const input of document.querySelectorAll('.comment-upload input')) {
    input.addEventListener('change', () => {
        const files = Array.from(input.files);
        const total = files.reduce((bytes, file) => bytes + file.size, 0);
        input.closest('label').querySelector('span').textContent = files.length
            ? files.map(file => file.name).join(', ') : 'Up to 4 files · 50 MB total';
        input.setCustomValidity(files.length > 4 || total > 50 * 1024 * 1024
            ? 'Choose up to four files totaling 50 MB or less.' : '');
        input.reportValidity();
    });
}
document.querySelector('#layout')?.addEventListener('click', e => {
    const compact = document.querySelector('.entries').classList.toggle('compact');
    e.currentTarget.setAttribute('aria-pressed', compact);
    e.currentTarget.querySelector('use').setAttribute('href', '/images/icons.svg#' + (compact ? 'list' : 'grid-2x2'));
});
for (const button of document.querySelectorAll('.share')) button.addEventListener('click', async () => {
    const url = new URL(button.dataset.url, location.origin).href;
    try {
        await navigator.clipboard.writeText(url);
        setButtonIcon(button, 'check', 'Copied!');
        setTimeout(() => setButtonIcon(button, 'share-2', 'Copy link'), 1800);
    } catch {
        window.prompt('Copy the post link:', url);
    }
});

const wizard = document.querySelector('#wizard');
if (wizard) {
    const tabs = [...wizard.querySelectorAll('.steps button')];
    const pages = [...wizard.querySelectorAll('.step')];
    const show = index => {
        pages.forEach((page, i) => page.hidden = i !== index);
        tabs.forEach((tab, i) => {
            tab.classList.toggle('done', i <= index);
            if (i === index) tab.setAttribute('aria-current', 'step');
            else tab.removeAttribute('aria-current');
        });
    };
    pages.forEach((page, i) => {
        tabs[i].onclick = () => show(i);
        page.querySelector('.next')?.addEventListener('click', () => show(i + 1));
        page.querySelector('.back')?.addEventListener('click', () => show(i - 1));
    });
    const invalid = pages.findIndex(page => page.querySelector('.danger'));
    show(invalid >= 0 ? invalid : Number(wizard.dataset.start) - 1);
    wizard.addEventListener('invalid', e => show(pages.indexOf(e.target.closest('.step'))), true);
}

const editor = wizard || document.querySelector('.published-editor form');
if (editor) {
    for (const field of editor.querySelectorAll('#title, #body')) {
        const count = () => field.nextElementSibling.textContent = `${field.value.length} / ${field.maxLength}`;
        field.addEventListener('input', count);
        count();
    }
    let edited = false;
    editor.addEventListener('input', e => { if (e.target.name) edited = true; });
    editor.addEventListener('submit', e => {
        if (editor.querySelector('[aria-busy=true]')) e.preventDefault();
        else edited = false;
    });
    window.addEventListener('beforeunload', e => {
        if (edited || editor.querySelector('[aria-busy=true]')) e.preventDefault();
    });
}

const appearance = document.querySelector('#appearance');
if (appearance) {
    const root = document.documentElement;
    appearance.hidden = false;
    for (const [key, attribute, fallback] of [['theme','mode','dark'], ['accent','accent','purple']]) {
        const buttons = [...appearance.querySelectorAll(`button[data-${attribute}]`)];
        const select = value => {
            root.dataset[key] = value;
            buttons.forEach(button => button.setAttribute('aria-pressed', button.dataset[attribute] === value));
        };
        const saved = root.dataset[key];
        select(buttons.some(b => b.dataset[attribute] === saved) ? saved : fallback);
        for (const button of buttons) {
            button.addEventListener('click', () => {
                select(button.dataset[attribute]);
                try { localStorage.setItem(`ngo-${key}`, root.dataset[key]); } catch { /* Session only. */ }
            });
        }
    }
}
for (const menu of document.querySelectorAll('.account details')) {
    document.addEventListener('click', event => {
        if (!menu.contains(event.target)) menu.open = false;
    });
    menu.addEventListener('keydown', event => {
        if (event.key === 'Escape') {
            menu.open = false;
            menu.querySelector('summary').focus();
        }
    });
}

const picker = document.querySelector('.portrait-picker');
if (picker) {
    const input = picker.querySelector('#picture');
    const remove = picker.querySelector('[type=checkbox]');
    const avatar = picker.querySelector('.avatar');
    const original = avatar.querySelector('img');
    const preview = new Image();
    preview.alt = '';
    function refreshPortrait() {
        if (preview.src) URL.revokeObjectURL(preview.src);
        preview.remove();
        if (original) original.hidden = !!remove?.checked;
        const file = input.files[0];
        if (!file || file.size > 5 * 1024 * 1024 || !['image/jpeg','image/png'].includes(file.type)) return;
        if (original) original.hidden = true;
        preview.src = URL.createObjectURL(file);
        avatar.append(preview);
    }
    input.addEventListener('change', () => {
        if (remove) remove.checked = false;
        refreshPortrait();
    });
    remove?.addEventListener('change', () => {
        if (remove.checked) input.value = '';
        refreshPortrait();
    });
    refreshPortrait();
}
