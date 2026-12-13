// Public information pages (SEO): only the light / dark switch. All content is plain HTML so search engines and AI assistants can read it.
import { applyTheme } from './core.js?v=25';
applyTheme();
document.getElementById('theme')?.addEventListener('click', () => {
  try { localStorage.setItem('lfa.theme', document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark'); } catch (e) { /* private mode */ }
  applyTheme();
});
