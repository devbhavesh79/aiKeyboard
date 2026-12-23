import './fast-timers';
import './use-temp-db'; // must be first: keeps tests away from your real data
import { runDictionaryGlossaryTests } from './unit/dictionary-glossary.test';
import { runPrivacySecurityTests } from './unit/privacy-security.test';
import { runAssistTests } from './unit/assist.test';

(async () => {
  try {
    runDictionaryGlossaryTests();
    runPrivacySecurityTests();
    await runAssistTests();
    console.log('\nAll unit tests passed.');
    process.exit(0);
  } catch (error: any) {
    console.error('\nTEST FAILED:', error?.stack || error);
    process.exit(1);
  }
})();
