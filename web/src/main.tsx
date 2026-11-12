import { render } from 'preact';
import { App } from './App';
import { Controller } from './controller';
import './styles.css';

const controller = new Controller();
render(<App controller={controller} />, document.body);
controller.start();
navigator.serviceWorker?.register('/sw.js').catch(() => undefined);
