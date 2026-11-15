import React from 'react';
import { StatusBar } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { IdentityGate } from './src/screens/IdentityGate';

function App(): React.JSX.Element {
  return (
    <SafeAreaProvider>
      <StatusBar barStyle="light-content" />
      <IdentityGate />
    </SafeAreaProvider>
  );
}

export default App;
