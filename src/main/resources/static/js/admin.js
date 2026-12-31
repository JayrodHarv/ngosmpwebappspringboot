const search = document.querySelector('#rule-search');
const rules = document.querySelectorAll('.rule');
search?.addEventListener('input', () => {
    const term = search.value.trim().toLowerCase();
    for (const row of rules) row.hidden = !row.firstElementChild.textContent.toLowerCase().includes(term);
});
