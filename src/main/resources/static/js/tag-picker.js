// Enhance the existing comma-separated field. It remains the submitted value.
(() => {
    const palette = document.querySelector('#palette');
    if (!palette) return;
    const grid = palette.querySelector('.color-grid');
    const free = palette.dataset.colors.split(',').filter(Boolean);
    for (const button of document.querySelectorAll('.tag-editor .tag-color')) {
        const fields = button.form.elements;
        const original = fields.color.value;
        button.onclick = async () => {
            const choices = original ? [...free, original] : free;
            const color = await openPalette(choices,fields.color.value,fields.name.value,'Apply');
            if (color) {
                fields.color.value = color;
                paint(button,color);
                button.textContent = `Change color · ${color}`;
            }
        };
    }
    const picker = document.querySelector('.tag-picker');
    if (!picker) return;
    const field = picker.querySelector('#tags');
    const colors = picker.querySelector('#tagColors');
    const world = document.querySelector('#color');
    const input = picker.querySelector('#tag-search');
    const chosen = picker.querySelector('#chosen-tags');
    const menu = picker.querySelector('#tag-options');
    const toggle = picker.querySelector('.tag-control>button');
    const status = picker.querySelector('#tag-status');
    const key = name => name.trim().normalize('NFC').toLowerCase();
    const tags = new Map();
    const selected = new Set();
    let active = -1;

    for (const item of menu.children) {
        tags.set(key(item.textContent), {name:item.textContent, color:item.dataset.color, saved:true});
    }

    function paint(element, color) {
        if (!color) {
            element.style.removeProperty('--pill');
            element.style.removeProperty('--pill-ink');
            return;
        }
        element.style.setProperty('--pill',color);
        element.style.setProperty('--pill-ink',colorInk(color));
    }

    // Start at red, follow the hue wheel, then finish with neutral shades.
    function swatch(color) {
        const [r,g,b] = color.slice(1).match(/../g).map(hex=>parseInt(hex,16));
        const high = Math.max(r,g,b), low = Math.min(r,g,b), delta = high-low;
        const lightness = .2126*r + .7152*g + .0722*b;
        let hue = 360;
        if (delta > 32) {
            const sector = high===r ? (g-b)/delta : high===g ? 2+(b-r)/delta : 4+(r-g)/delta;
            hue = (sector*60+360)%360;
        }
        return {color, hue, lightness};
    }

    // Unsaved choices are also reserved within this form. An edited world may keep its own color.
    function choose(tag) {
        expand(false);
        const occupied = new Set([...selected].map(id=>tags.get(id)).filter(t=>t!==tag).map(t=>t.color));
        if (tag && world) occupied.add(world.value);
        const choices = free.filter(color=>!occupied.has(color));
        if (!tag && world.dataset.original) choices.push(world.dataset.original);
        return openPalette(choices,tag ? tag.color : world.value,tag?.name,
            tag && !selected.has(key(tag.name)) ? 'Add tag' : 'Apply');
    }

    function openPalette(choices,initialColor,tagName,action) {
        const swatches = choices.map(swatch).sort((a,b)=>a.hue-b.hue || b.lightness-a.lightness);
        const title = tagName == null ? 'World' : `#${tagName}`;
        const preview = palette.querySelector('#color-preview');
        const apply = palette.querySelector('#apply-color');
        palette.querySelector('h2').textContent = tagName == null ? 'Timeline color' : `Color for ${title}`;
        apply.textContent = action;
        apply.disabled = true;
        preview.textContent = choices.length ? 'Choose a color' : 'No colors available';
        paint(preview,null);
        grid.replaceChildren();
        let current = null;
        function select(button) {
            if (current) current.setAttribute('aria-checked','false');
            current = button;
            button.setAttribute('aria-checked','true');
            for (const node of grid.querySelectorAll('button')) node.tabIndex = node===button ? 0 : -1;
            preview.textContent = `${title} · ${button.value}`;
            paint(preview,button.value);
            apply.disabled = false;
        }
        for (const {color} of swatches) {
            const button = document.createElement('button');
            button.type = 'button';
            button.value = button.title = color;
            button.setAttribute('role','radio');
            button.setAttribute('aria-label',color);
            button.setAttribute('aria-checked','false');
            button.tabIndex = -1;
            paint(button,color);
            button.onclick = () => select(button);
            grid.append(button);
            if (color===initialColor) select(button);
        }
        const initial = current || grid.querySelector('button');
        if (initial) initial.tabIndex = 0;
        grid.onkeydown = event => {
            if (!['ArrowLeft','ArrowRight','ArrowUp','ArrowDown'].includes(event.key)) return;
            event.preventDefault();
            const columns = getComputedStyle(grid).gridTemplateColumns.split(' ').length;
            const offset = {ArrowLeft:-1,ArrowRight:1,ArrowUp:-columns,ArrowDown:columns}[event.key];
            const next = grid.children[[...grid.children].indexOf(event.target)+offset];
            if (next) { select(next); next.focus(); }
        };
        palette.querySelector('#cancel-color').onclick = () => palette.close('');
        apply.onclick = () => palette.close(current.value);
        palette.returnValue = '';
        palette.showModal();
        grid.scrollTop = 0;
        initial?.focus();
        return new Promise(resolve => {
            palette.addEventListener('close', () => resolve(palette.returnValue), {once:true});
        });
    }

    if (world) {
        const button = document.querySelector('#choose-world-color');
        if (!free.includes(world.value) && world.value!==world.dataset.original) world.value='';
        const refresh = () => {
            button.textContent = world.value ? `Change color · ${world.value}` : 'Choose a color';
            paint(button,world.value);
        };
        button.onclick = async () => {
            const color = await choose(null);
            if (!color) return;
            world.value = color;
            world.dispatchEvent(new Event('input',{bubbles:true}));
            refresh();
        };
        refresh();
    }

    async function add(name) {
        const id = key(name);
        if (tags.has(id)) {
            selected.add(id);
            return true;
        }
        const tag = {name};
        const color = await choose(tag);
        if (!color) return false;
        tag.color = color;
        tags.set(id,tag);
        selected.add(id);
        return true;
    }
    const pending = colors.value.split(',');
    field.value.split(',').forEach((part,i) => {
        const name = part.trim(), id = key(name);
        if (!name) return;
        if (!tags.has(id)) tags.set(id,{name,color:free.includes(pending[i]) ? pending[i] : ''});
        selected.add(id);
    });

    function expand(open) {
        menu.hidden = !open;
        toggle.setAttribute('aria-expanded', open);
        toggle.setAttribute('aria-label', open ? 'Hide tags' : 'Show tags');
        input.setAttribute('aria-expanded', open);
        input.removeAttribute('aria-activedescendant');
        active = -1;
    }

    function renderChosen() {
        chosen.replaceChildren();
        for (const id of selected) {
            const tag = tags.get(id);
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'remove-tag';
            button.setAttribute('aria-label', 'Remove ' + tag.name);
            button.onclick = () => {
                remove(id);
                saveSelection();
            };
            if (tag.saved) {
                button.textContent = '#' + tag.name;
                paint(button,tag.color);
                chosen.append(button);
            } else {
                const chip = document.createElement('span');
                chip.className = 'pending-tag';
                paint(chip,tag.color);
                const edit = document.createElement('button');
                edit.type = 'button';
                edit.textContent = '#' + tag.name + (tag.color ? '' : ' · Choose color');
                edit.title = 'Change tag color';
                edit.onclick = async () => {
                    const color = await choose(tag);
                    if (color) { tag.color = color; saveSelection(); }
                };
                chip.append(edit,button);
                chosen.append(chip);
            }
        }
        colors.value = [...selected].map(id => tags.get(id).color || '').join(',');
        status.textContent = `${selected.size} / 10 tags`;
    }

    function remove(id) {
        selected.delete(id);
        if (!tags.get(id).saved) tags.delete(id);
    }

    function saveSelection() {
        field.value = [...selected].map(id => tags.get(id).name).join(',');
        field.dispatchEvent(new Event('input', {bubbles:true}));
        input.value = '';
        renderChosen();
        input.focus({preventScroll:true});
        showOptions();
    }

    function option(name, color, create) {
        const id = key(name);
        const item = document.createElement('div');
        item.id = 'tag-choice-' + menu.childElementCount;
        item.setAttribute('role','option');
        item.setAttribute('aria-selected',selected.has(id));
        if (create) {
            item.textContent = `+ Create “${name}”`;
        } else {
            const pill = document.createElement('span');
            pill.className = 'tag-option-pill';
            pill.textContent = '#' + name;
            paint(pill,color);
            item.append(pill);
        }
        if (selected.size >= 10 && !selected.has(id)) {
            item.setAttribute('aria-disabled','true');
        } else {
            item.onclick = async () => {
                if (selected.has(id)) remove(id);
                else if (!await add(name)) return;
                saveSelection();
            };
        }
        menu.append(item);
    }

    function showOptions() {
        const name = input.value.trim();
        const query = key(name);
        const tooLong = [...name].length > 50;
        menu.replaceChildren();
        for (const [id,tag] of tags) {
            if (id.includes(query)) option(tag.name,tag.color,false);
        }
        if (query && !tags.has(query) && !tooLong && !name.includes(',')) option(name,null,true);
        status.textContent = tooLong ? 'Use at most 50 characters per tag.' :
            selected.size >= 10 ? '10 / 10 tags · Remove a tag to add another.' :
            `${selected.size} / 10 tags`;
        if (!menu.children.length) {
            const hint = document.createElement('p');
            hint.textContent = tooLong ? 'Shorten the tag name.' : 'Type a name to create a tag.';
            menu.append(hint);
        }
        expand(true);
        const control = input.getBoundingClientRect();
        menu.classList.toggle('above', control.bottom + menu.offsetHeight + 24 > innerHeight &&
            control.top > menu.offsetHeight + 24);
        menu.scrollTop = 0;
    }

    input.oninput = async () => {
        if (input.value.includes(',')) {
            const parts = input.value.split(',');
            while (parts.length > 1) {
                const name = parts[0].trim();
                if (selected.size >= 10 || [...name].length > 50) break;
                if (name && !await add(name)) break;
                parts.shift();
            }
            saveSelection();
            input.value = parts.join(',').trimStart();
        }
        showOptions();
    };
    input.onkeydown = async event => {
        if (event.isComposing) return;
        if (event.key === 'Escape') {
            expand(false);
        } else if (event.key === 'Backspace' && !input.value && selected.size) {
            remove([...selected].at(-1));
            saveSelection();
        } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
            event.preventDefault();
            if (menu.hidden) showOptions();
            const items = menu.querySelectorAll('[role=option]:not([aria-disabled])');
            if (!items.length) return;
            items[active]?.classList.remove('highlight');
            const step = event.key === 'ArrowDown' ? 1 : -1;
            active = active < 0 && step < 0 ? items.length-1 : (active+step+items.length)%items.length;
            items[active].classList.add('highlight');
            input.setAttribute('aria-activedescendant',items[active].id);
            items[active].scrollIntoView({block:'nearest'});
        } else if (event.key === 'Enter') {
            event.preventDefault();
            if (active >= 0) document.getElementById(input.getAttribute('aria-activedescendant')).click();
            else if (!input.value.trim()) {
                if (menu.hidden) showOptions(); else expand(false);
            }
            else if (selected.size < 10 && [...input.value.trim()].length <= 50 && !input.value.includes(',')) {
                if (await add(input.value.trim())) saveSelection();
            }
        }
    };
    input.onfocus = input.onclick = showOptions;
    menu.onmousedown = event => event.preventDefault();
    toggle.onmousedown = event => event.preventDefault();
    toggle.onclick = () => {
        const open = menu.hidden;
        input.focus();
        if (open) showOptions(); else expand(false);
    };
    document.addEventListener('click', event => {
        if (!event.composedPath().includes(picker)) expand(false);
    });
    picker.addEventListener('focusout', event => {
        if (!picker.contains(event.relatedTarget)) expand(false);
    });
    field.type = 'hidden';
    colors.disabled = false;
    picker.querySelector('label').htmlFor = input.id;
    picker.querySelector('#tag-help').textContent = 'Select existing tags or type a new name and press Enter to choose its color.';
    picker.querySelector('.tag-control').hidden = false;
    renderChosen();
})();
