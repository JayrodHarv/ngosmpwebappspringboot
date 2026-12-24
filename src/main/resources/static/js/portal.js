// Shared interaction for server-rendered pages.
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
document.querySelector('#layout')?.addEventListener('click', e => {
    const compact = document.querySelector('.entries').classList.toggle('compact');
    e.currentTarget.setAttribute('aria-pressed', compact);
    e.currentTarget.querySelector('use').setAttribute('href', '/images/icons.svg#' + (compact ? 'list' : 'grid-2x2'));
});
document.querySelector('.share')?.addEventListener('click', async e => {
    const button = e.currentTarget;
    try {
        await navigator.clipboard.writeText(location.href.split('#')[0]);
        button.textContent = 'Copied!';
    } catch {
        window.prompt('Copy the post link:', location.href.split('#')[0]);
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

const themeButton = document.querySelector('#theme');
if (themeButton) {
    const root = document.documentElement;
    const nextTheme = () => root.dataset.theme === 'dark' ? 'light' : 'dark';
    function updateLabel() {
        themeButton.title = `Switch to ${nextTheme()} mode`;
        themeButton.setAttribute('aria-label', themeButton.title);
    }
    themeButton.hidden = false;
    updateLabel();
    themeButton.addEventListener('click', () => {
        root.dataset.theme = nextTheme();
        updateLabel();
        try { localStorage.setItem('ngo-theme', root.dataset.theme); } catch { /* Session only. */ }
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
