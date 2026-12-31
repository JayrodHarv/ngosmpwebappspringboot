// One independent request per file. A failed upload must not roll back the rest.
for (const editor of document.querySelectorAll('.media-editor')) setupEditor(editor);

function setupEditor(editor) {
    const post = editor.dataset.post;
    const endpoint = `/posts/${post}/media`;
    const queue = editor.querySelector('.queue');
    const progress = editor.querySelector('.progress');
    const failures = editor.querySelector('.failures');
    const drop = editor.querySelector('.drop');
    const picker = drop?.querySelector('input');
    const csrf = document.querySelector('meta[name=_csrf]').content;
    const header = document.querySelector('meta[name=_csrf_header]').content;
    const buttons = editor.closest('form')?.querySelectorAll('[type=submit]') || [];
    let busy = false;

    function setBusy(value) {
        busy = value;
        editor.setAttribute('aria-busy', String(value));
        if (picker) picker.disabled = value;
        for (const button of buttons) button.disabled = value;
        queue.inert = value;
    }

    async function request(path, data) {
        const response = await fetch(path, {method: 'POST', headers: {[header]: csrf, Accept: 'application/json'}, body: data});
        const result = await response.json().catch(() => null);
        if (!response.ok || !Array.isArray(result)) {
            const messages = {
                401: 'Sign in again before uploading.', 403: 'Refresh this page to check your access.',
                409: 'Check for a duplicate file or the 20-file limit.', 413: 'File exceeds 50 MB.',
                415: 'Unsupported or unreadable image or video.'
            };
            throw new Error(messages[response.status] || result?.detail || 'Could not save this change. Try again.');
        }
        render(result);
    }

    function render(files) {
        editor.dispatchEvent(new CustomEvent('media-list', {bubbles:true, detail:files}));
        queue.replaceChildren();
        editor.querySelector('.total').textContent = files.length;
        files.forEach((file, index) => {
            const tile = document.createElement('figure');
            const video = file.mime.startsWith('video/');
            const preview = document.createElement(video ? 'video' : 'img');
            preview.src = `/media/${post}/${file.id}`;
            if (video) { preview.controls = true; preview.preload = 'metadata'; }
            else preview.alt = file.name;
            const caption = document.createElement('figcaption');
            caption.textContent = `${file.name} · ${(file.bytes / 1048576).toFixed(2)} MB`;
            caption.title = file.name;
            const controls = document.createElement('div');
            controls.className = 'row';
            tile.append(preview, caption, controls);
            if (!index) {
                const badge = document.createElement('span');
                badge.className = 'cover';
                badge.textContent = 'Cover';
                tile.append(badge);
            }
            function action(command, label, text) {
                const button = document.createElement('button');
                button.type = 'button';
                button.className = 'btn';
                button.textContent = text;
                button.title = label;
                button.setAttribute('aria-label', `${label}: ${file.name}`);
                button.onclick = async () => {
                    if (busy || (command === 'remove' && !confirm(`Remove ${file.name} from this post?`))) return;
                    setBusy(true);
                    failures.textContent = '';
                    try {
                        await request(`${endpoint}/${file.id}/${command}`);
                        progress.textContent = 'Media changes saved.';
                    } catch (error) { failures.textContent = error.message; }
                    finally { setBusy(false); }
                };
                controls.append(button);
            }
            if (index) action('left', 'Move left', 'Earlier');
            if (index < files.length - 1) action('right', 'Move right', 'Later');
            if (index) action('cover', 'Set cover', 'Cover');
            action('remove', 'Remove', 'Remove');
            queue.append(tile);
        });
    }

    async function upload(files) {
        if (busy || !files.length) return;
        setBusy(true);
        failures.textContent = '';
        let saved = 0;
        try {
            for (const [index, file] of files.entries()) {
                progress.textContent = `Uploading ${index + 1} of ${files.length}: ${file.name}`;
                const data = new FormData();
                data.append('file', file);
                try {
                    if (file.size > 50 * 1048576) throw new Error('File exceeds 50 MB.');
                    if (queue.childElementCount >= 20) throw new Error('Maximum 20 files per post.');
                    await request(endpoint, data);
                    saved++;
                } catch (error) { failures.textContent += `${file.name}: ${error.message}\n`; }
            }
        } finally {
            progress.textContent = `Saved ${saved} of ${files.length} files.`;
            setBusy(false);
        }
    }
    render([...queue.children].map(el => ({...el.dataset})));
    if (!picker) return;
    picker.onchange = () => { upload([...picker.files]); picker.value = ''; };
    drop.onkeydown = e => { if (['Enter', ' '].includes(e.key)) { e.preventDefault(); picker.click(); } };
    drop.ondragover = e => { e.preventDefault(); drop.classList.add('hover'); };
    drop.ondragleave = () => drop.classList.remove('hover');
    drop.ondrop = e => { e.preventDefault(); drop.classList.remove('hover'); upload([...e.dataTransfer.files]); };
}
