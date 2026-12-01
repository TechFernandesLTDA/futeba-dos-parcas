import { getFunctions, connectFunctionsEmulator } from 'firebase/functions';
import { app } from './firebase';
import { shouldUseFirebaseEmulators } from './firebaseEmulatorMode';
import { emulatorPorts } from './firebaseEmulatorPorts';
import { createLogger } from '../utils/logger';

const logger = createLogger('FirebaseFunctions');

export const functions = getFunctions(app, 'southamerica-east1');

if (shouldUseFirebaseEmulators) {
  try {
    connectFunctionsEmulator(functions, '127.0.0.1', emulatorPorts.functions);
  } catch (err) {
    logger.warn('Emulator wiring skipped:', err);
  }
}
