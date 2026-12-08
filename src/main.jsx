import React from 'react';
import { createRoot } from 'react-dom/client';
import './theme.css';
import App from './App.jsx';
import { storage } from './lib/storage.js';
import { native } from './lib/native.js';
import { initStore } from './store.js';
import { loadSfx } from './sfx.js';

(async () => {
  await storage.init();
  await native.init();
  loadSfx();
  createRoot(document.getElementById('app')).render(<App />);
  initStore();
})();
