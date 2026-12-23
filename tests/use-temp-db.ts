import fs from 'fs';
import os from 'os';
import path from 'path';

process.env.AI_KEYBOARD_DB = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'ai-keyboard-test-')), 'test.db');
