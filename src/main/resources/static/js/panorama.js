const film = document.querySelector('.panorama video');
const tour = document.querySelector('.tour');
const togglePlayback = document.querySelector('#tour-play');
const scenes = [
    ['ngo', 'No Go Outside'],
    ['grontburg', 'Grontburg'],
    ['summerset', 'Summerset']
];
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
let scene = 0;
let failures = 0;
let paused = reducedMotion.matches || navigator.connection?.saveData;
try { paused ||= localStorage.getItem('ngo-tour') === 'paused'; } catch { /* Storage unavailable. */ }
let visible = true;

function playScene() {
    if (paused || document.hidden || !visible) return;
    const [file, title] = scenes[scene];
    document.querySelector('#location-name').textContent = title;
    const url = `/images/world/${file}.mp4`;
    if (film.getAttribute('src') !== url) film.src = url;
    film.muted = true;
    film.play().catch(error => {
        if (error.name === 'NotAllowedError') {
            paused = true;
            setButtonIcon(togglePlayback, 'play', 'Play');
        }
    });
}

function nextScene() {
    scene = (scene + 1) % scenes.length;
    playScene();
}

function setPaused(value) {
    paused = value;
    if (paused) film.pause();
    else playScene();
    setButtonIcon(togglePlayback, paused ? 'play' : 'pause', paused ? 'Play' : 'Pause');
}

film.addEventListener('ended', nextScene);
film.addEventListener('playing', () => {
    failures = 0;
    setButtonIcon(togglePlayback, 'pause', 'Pause');
});
film.addEventListener('error', () => {
    if (++failures < scenes.length) nextScene();
    else {
        film.removeAttribute('src');
        film.load();
        tour.hidden = true;
    }
});
togglePlayback.addEventListener('click', () => {
    setPaused(!paused);
    try { localStorage.setItem('ngo-tour', paused ? 'paused' : 'playing'); } catch { /* Session only. */ }
});
document.querySelector('#tour-next').addEventListener('click', () => {
    paused = false;
    nextScene();
});
reducedMotion.addEventListener('change', event => { if (event.matches) setPaused(true); });
document.addEventListener('visibilitychange', () => document.hidden ? film.pause() : playScene());
new IntersectionObserver(([entry]) => {
    visible = entry.isIntersecting;
    if (visible) playScene();
    else film.pause();
}).observe(film);
tour.hidden = false;
