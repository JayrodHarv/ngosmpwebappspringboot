// Store UTC consistently while letting players use the clock on their device.
for (const time of document.querySelectorAll('time.utc')) {
    const instant = new Date(time.textContent.trim() + 'Z');
    time.dateTime = instant.toISOString();
    time.textContent = instant.toLocaleString(undefined, {dateStyle:'medium', timeStyle:'short'});
}

const pollEditor = document.querySelector('#poll-editor');
if (pollEditor) setupPoll(pollEditor);

function setupPoll(section) {
    const form = section.closest('form');
    const choices = section.querySelector('.choices');
    const add = section.querySelector('.add-choice');
    const pickers = form.querySelector('.image-pickers');
    const selected = new WeakMap();
    let files = [];

    const dates = [...section.querySelectorAll('[type=datetime-local]')];
    section.querySelector('#poll-zone').textContent = 'Your time zone: ' + Intl.DateTimeFormat().resolvedOptions().timeZone;
    for (const input of dates) {
        if (!input.value) continue;
        const date = new Date(input.value + 'Z');
        input.value = new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0,16);
    }
    form.addEventListener('formdata', ({formData}) => {
        for (const input of dates) {
            if (input.value) formData.set(input.name, new Date(input.value).toISOString().slice(0,16));
        }
    });

    function appendChoice() {
        choices.append(section.querySelector('#blank-choice').content.cloneNode(true));
    }
    function redraw() {
        add.disabled = choices.childElementCount >= 20;
        pickers.replaceChildren();
        [...choices.children].forEach((row, index) => {
            const label = `Option ${index + 1}`;
            row.querySelector('legend').textContent = label;
            row.querySelector('.remove-choice').disabled = choices.childElementCount <= 2;
            if (!selected.has(row)) selected.set(row, new Set([...row.querySelectorAll('.saved-image')].map(el => el.value)));
            if (!files.length) return;
            const group = document.createElement('fieldset');
            const legend = document.createElement('legend');
            legend.textContent = row.querySelector('[name=choiceTitle]').value || label;
            group.append(legend);
            const checked = selected.get(row);
            for (const file of files) {
                const tile = document.createElement('label');
                const checkbox = document.createElement('input');
                const preview = new Image();
                checkbox.type = 'checkbox';
                checkbox.name = `image${index}`;
                checkbox.value = String(file.id);
                checkbox.checked = checked.has(checkbox.value);
                checkbox.onchange = () => checkbox.checked ? checked.add(checkbox.value) : checked.delete(checkbox.value);
                preview.src = `/media/${form.querySelector('.media-editor').dataset.post}/${file.id}`;
                preview.alt = file.name;
                tile.append(checkbox, preview);
                group.append(tile);
            }
            pickers.append(group);
        });
    }
    while (choices.childElementCount < 2) appendChoice();
    redraw();
    add.onclick = () => {
        appendChoice();
        redraw();
        choices.lastElementChild.querySelector('input').focus();
    };
    choices.addEventListener('click', event => {
        if (!event.target.matches('.remove-choice')) return;
        event.target.closest('fieldset').remove();
        redraw();
        choices.querySelector('input').dispatchEvent(new Event('input', {bubbles:true}));
    });
    choices.addEventListener('change', redraw);
    // A form submit can also come from the first step (Enter or Save Draft).
    form.addEventListener('submit', redraw);
    form.addEventListener('media-list', event => {
        files = event.detail.filter(file => file.mime.startsWith('image/'));
        redraw();
    });
}

const ballotForm = document.querySelector('#cast-vote');
ballotForm?.addEventListener('submit', event => {
    const count = ballotForm.querySelectorAll('input[name=option]:checked').length;
    const limit = Number(ballotForm.dataset.limit);
    if (count && count <= limit) return;
    event.preventDefault();
    const error = ballotForm.querySelector('#ballot-error');
    error.hidden = false;
    error.textContent = count ? `Choose no more than ${limit} options.` : 'Choose an option to vote.';
});
