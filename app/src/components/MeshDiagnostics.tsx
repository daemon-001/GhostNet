import React, { useState } from 'react';
import { Share, Text, View } from 'react-native';
import { Button } from './Button';
import { meshStyles as s } from './MeshUI';
import { getDiagnostics } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
export function MeshDiagnostics() {
  const snapshot = useMeshStore(state => state.snapshot);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [details, setDetails] = useState('');
  async function showDetails() {
    setBusy(true);
    setError('');
    try {
      setDetails(await getDiagnostics());
    } catch {
      setError('Could not load diagnostics. Try again.');
    } finally {
      setBusy(false);
    }
  }
  async function exportReport() {
    setBusy(true);
    setError('');
    try {
      const report = await getDiagnostics();
      await Share.share({ title: 'GhostNet diagnostics', message: report });
    } catch {
      setError('Could not prepare diagnostics. Try again.');
    } finally {
      setBusy(false);
    }
  }
  return (
    <View style={s.panel}>
      <Text accessibilityRole="header" style={s.title}>
        Live network facts
      </Text>
      <Text style={s.body}>
        Connected peers:{' '}
        {snapshot ? snapshot.peers.filter(p => p.connected).length : 'Unknown'}
      </Text>
      <Text style={s.body}>
        Queued packets: {snapshot?.queued ?? 'Unknown'}
      </Text>
      <Text style={s.body}>
        Relayed this session: {snapshot?.relayed ?? 'Unknown'}
      </Text>
      <Text style={s.body}>
        Received this session: {snapshot?.received ?? 'Unknown'}
      </Text>
      <Text style={s.body}>
        Rejected this session: {snapshot?.rejected ?? 'Unknown'}
      </Text>
      {snapshot?.rejectionCode ? (
        <Text style={s.body}>Last rejection: {snapshot.rejectionCode}</Text>
      ) : null}
      <Text style={s.body}>
        A queued or forwarded packet is not a delivery receipt.
      </Text>
      <Button
        label={
          busy
            ? 'Loading details…'
            : details
            ? 'Refresh diagnostic details'
            : 'Show diagnostic details'
        }
        disabled={busy}
        variant="secondary"
        onPress={showDetails}
      />
      {details ? (
        <Text selectable style={s.body}>
          {details}
        </Text>
      ) : null}
      <Button
        label={busy ? 'Preparing report…' : 'Export diagnostics'}
        disabled={busy}
        variant="secondary"
        onPress={exportReport}
      />
      <Text style={s.body}>
        The report includes versions, radio state, and counters. Names,
        identities, message text, and keys are excluded.
      </Text>
      {error ? <Text style={s.error}>{error}</Text> : null}
    </View>
  );
}
