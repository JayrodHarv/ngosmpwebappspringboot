// The server-rendered list is also the accessible, no-script version of the archive.
(() => {
    const byId = id => document.getElementById(id);
    const list = byId('history-list');
    const cards = [...list.children];
    if (!cards.length) return;
    const graphic = byId('graphic'), chart = byId('chart'), scroll = byId('history-scroll');
    const year = byId('history-year'), group = byId('history-group'), zoom = byId('history-zoom');
    const search = byId('history-search'), sort = byId('history-sort'), empty = byId('history-empty');
    const [minus, reset, plus] = zoom.children;
    const years = new Set();
    const periods = [], entries = [];
    let scale = 100, showingList = false;
    const yearOf = date => Number(date.slice(0,4));
    for (const card of cards) {
        const color = card.dataset.color;
        if (color) card.style.setProperty('--world',color);
        const title = card.querySelector('h3').textContent;
        const href = card.querySelector('.world-link')?.href;
        for (const row of card.querySelectorAll('[data-start]')) {
            const {start,end} = row.dataset;
            for (let y=yearOf(start); y<=yearOf(end || start); y++) years.add(y);
            periods.push({start,end,title,href,color,dates:row.textContent.trim().replace(/\s+/g,' ')});
        }
        for (const link of card.querySelectorAll('[data-date]')) {
            const date = link.dataset.date;
            years.add(yearOf(date));
            entries.push({date,href:link.href,title:link.querySelector('b').textContent,
                when:link.querySelector('time').innerText.replace(/\s+/g,' ')});
        }
    }
    periods.sort((a,b)=>a.start.localeCompare(b.start));
    entries.sort((a,b)=>a.date.localeCompare(b.date));
    const ordered = [...years].sort((a,b)=>a-b);
    for (const y of ordered) year.add(new Option(y,y));
    const selectedYears = () => year.value ? [Number(year.value)] : ordered;

    function element(tag,parent,text) {
        const node = document.createElement(tag);
        if (text!=null) node.textContent = text;
        parent.append(node);
        return node;
    }

    function filterList() {
        const query = search.value.trim().toLowerCase();
        let any = false;
        for (const section of list.children) {
            let matched = false;
            for (const card of section.querySelectorAll('.world-card')) {
                card.hidden = !card.querySelector('h3').textContent.toLowerCase().includes(query);
                if (!card.hidden) matched = true;
            }
            section.hidden = !matched;
            if (matched) any = true;
        }
        empty.hidden = !showingList || any;
    }

    function drawList() {
        const newest = sort.value==='newest';
        const buckets = group.value==='year' ? [...selectedYears()] : [Number(year.value)];
        if (newest) buckets.reverse();
        const expanded = new Set([...list.querySelectorAll('details[open]')].map(card=>card.dataset.key));
        list.replaceChildren();
        for (const y of buckets) {
            const section = element('div',list);
            if (y && group.value==='year') element('h2',section,y);
            const matches = [];
            for (const source of cards) {
                const card = source.cloneNode(true);
                if (y) {
                    for (const row of card.querySelectorAll('[data-start]')) {
                        const {start,end} = row.dataset;
                        if (yearOf(start)>y || yearOf(end || start)<y) row.remove();
                    }
                    for (const link of card.querySelectorAll('[data-date]')) {
                        if (yearOf(link.dataset.date)!==y) link.remove();
                    }
                }
                // The server supplies visits and posts in ascending date order.
                const visits = [...card.querySelectorAll('[data-start]')];
                const posts = [...card.querySelectorAll('[data-date]')];
                if (newest) {
                    card.querySelector('.play-dates').prepend(...visits.reverse());
                    card.querySelector('.history-entries').prepend(...posts.reverse());
                }
                const count = posts.length;
                const first = visits[0]?.dataset.start || posts[0]?.dataset.date;
                if (!first) continue;
                card.dataset.key = `${y}:${card.querySelector('.world-link')?.href || 'events'}`;
                card.open = expanded.has(card.dataset.key);
                card.querySelector('.world-count').textContent = `${count} ${count===1?'post':'posts'}`;
                matches.push({first,card});
            }
            matches.sort((a,b)=>newest ? b.first.localeCompare(a.first) : a.first.localeCompare(b.first));
            section.append(...matches.map(item=>item.card));
        }
        filterList();
    }

    // Each month has one column. Account for leap days and split visits at New Year.
    function position(date,y,after=false) {
        const [day,time] = date.split('T');
        const [yr,m,d] = day.split('-').map(Number);
        const [hour,minute,second=0] = time ? time.split(':').map(Number) : [0,0];
        const fraction = (hour*3600+minute*60+second)/86400;
        if (yr!==y) return yr<y ? 0 : 1;
        return (m-1+(d-1+fraction+Number(after))/new Date(Date.UTC(y,m,0)).getUTCDate())/12;
    }
    function row(y) {
        const line = element('div',chart);
        element('strong',line,y);
        return element('div',line);
    }
    function drawYear(y) {
        const track = row(y), width = track.clientWidth;
        const ends = [];
        for (const visit of periods) {
            const {start,end,color,title,href,dates} = visit;
            if (yearOf(start)>y || yearOf(end || start)<y) continue;
            const left = position(start,y)*width;
            const size = Math.max(10,position(end || start,y,true)*width-left);
            const x = Math.min(left,width-size);
            const bar = element('a',track);
            bar.href = href;
            bar.className = end ? 'duration' : 'duration open-end';
            bar.title = `${title} · ${dates}`;
            bar.setAttribute('aria-label',bar.title);
            bar.style.setProperty('--world',color);
            if (colorInk(color)==='#fff') bar.classList.add('dark-bar');
            bar.style.width = size+'px';
            bar.style.left = x+'px';
            const label = element('span',bar,title).offsetWidth+16;
            // Reserve space for the text as well as the bar. Try another lane on collision.
            for (let lane=0;lane<=ends.length;lane++) {
                const last = (ends[lane] ?? -10)+10;
                const before = label>size && x-label>=last;
                const right = x+size+(label>size && !before ? label : 0);
                if (lane<ends.length && (x<last || right>width+1)) continue;
                if (label>size) bar.classList.add(before?'before':'after');
                ends[lane] = right;
                bar.style.top = (18+lane*38)+'px';
                break;
            }
        }
        track.style.height = 64+Math.max(0,ends.length-1)*38+'px';
        const clusters = [];
        for (const post of entries.filter(p=>yearOf(p.date)===y)) {
            const x = Math.min(width-18,position(post.date,y)*width);
            const last = clusters.at(-1);
            if (last && x-last.x<22) last.posts.push(post);
            else clusters.push({x,posts:[post]});
        }
        for (const {x,posts} of clusters) {
            const post = posts[0], single = posts.length===1;
            const marker = element(single?'a':'button',track,single?'◆':posts.length);
            marker.className = 'post-pin';
            if (single) marker.href = post.href;
            else marker.onclick = () => {
                year.value = y;
                search.value = '';
                showingList = true;
                render();
                const links = new Set(posts.map(p=>p.href));
                for (const item of list.querySelectorAll('[data-date]')) {
                    if (links.has(item.href)) item.closest('details').open = true;
                }
                list.querySelector('details[open] summary')?.focus();
            };
            marker.title = single ? `${post.when} · ${post.title}` : `Show ${posts.length} nearby posts in the list`;
            marker.setAttribute('aria-label',marker.title);
            marker.style.left = x+'px';
        }
    }
    function drawChart() {
        reset.textContent = `${scale}%`;
        minus.disabled = scale===100;
        plus.disabled = scale===250;
        chart.style.width = scale+'%';
        chart.style.minWidth = scale*9.6+'px';
        chart.replaceChildren();
        const months = row('Year');
        for (const month of 'Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec'.split(' ')) element('span',months,month);
        selectedYears().forEach(drawYear);
    }
    function render() {
        graphic.hidden = zoom.hidden = showingList;
        list.hidden = group.hidden = sort.hidden = search.hidden = !showingList;
        empty.hidden = true;
        byId('chart-view').setAttribute('aria-pressed',!showingList);
        byId('list-view').setAttribute('aria-pressed',showingList);
        if (showingList) drawList(); else drawChart();
    }
    byId('chart-view').onclick = () => { showingList=false; render(); };
    byId('list-view').onclick = () => { showingList=true; render(); };
    year.onchange = group.onchange = sort.onchange = render;
    search.oninput = filterList;
    minus.onclick = () => { scale-=25; drawChart(); };
    plus.onclick = () => { scale+=25; drawChart(); };
    reset.onclick = () => { scale=100; drawChart(); };
    document.querySelector('.history-tools').hidden=false;
    render();
    scroll.scrollLeft = (chart.clientWidth-scroll.clientWidth)/2;
    document.fonts.ready.then(()=>{ if (!showingList) drawChart(); });
    window.addEventListener('resize',()=>{ if (!showingList) drawChart(); });
})();
