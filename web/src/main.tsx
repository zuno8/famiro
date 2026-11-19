import { render } from 'preact';
import { App } from './App';
import { Controller } from './controller';
import { installed } from './device';
import './styles.css';

const controller = new Controller();
const home = installed();
render(<App controller={controller} home={home} />, document.body);
if (home) controller.start();
navigator.serviceWorker?.register('/sw.js').catch(() => undefined);
