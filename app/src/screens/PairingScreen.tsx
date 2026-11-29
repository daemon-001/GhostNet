import React, { useState } from 'react';
import { Alert, Pressable, StyleSheet, Text, View } from 'react-native';
import { Button } from '../components/Button';
import { GhostMark } from '../components/GhostMark';
import { MeshError, meshStyles as s } from '../components/MeshUI';
import { confirmPeer, connectContact } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
import { colors } from '../theme/colors';

export function PairingScreen({
  peerId,
  onBack,
  onChat,
}: {
  peerId: string;
  onBack: () => void;
  onChat: () => void;
}) {
  const peer = useMeshStore(state =>
    state.snapshot?.peers.find(person => person.id === peerId),
  );
  const busy = useMeshStore(state => state.busy);
  const act = useMeshStore(state => state.act);
  const [details, setDetails] = useState(false);
  const connected = peer?.trust === 'TRUSTED';
  const incoming = peer?.confirmedRemote && !peer?.confirmedLocal;
  function remove() {
    if (!peer) return;
    Alert.alert(
      'Remove this contact?',
      'Your history stays here. Pending messages stop sending, and both people must accept a new connection.',
      [
        { text: 'Cancel', style: 'cancel' },
        {
          text: 'Remove',
          style: 'destructive',
          onPress: () => act(() => connectContact(peer.id, false)),
        },
      ],
    );
  }
  return (
    <>
      <Button label="Back" variant="secondary" onPress={onBack} />
      <View style={styles.person}>
        <View style={styles.avatar}>
          <GhostMark size={62} dim />
        </View>
        <Text accessibilityRole="header" style={styles.name}>
          {peer?.name ?? 'Nearby phone'}
        </Text>
        <Text style={styles.presence}>
          {peer?.connected
            ? peer.transport || 'A connection is available'
            : 'Not connected right now'}
        </Text>
      </View>
      <View style={s.panel}>
        <Text style={s.title}>
          {connected
            ? 'You’re connected.'
            : incoming
            ? peer?.name + ' wants to connect.'
            : peer?.confirmedLocal
            ? 'Connection requested.'
            : 'Make a connection.'}
        </Text>
        <Text style={s.body}>
          {connected
            ? 'This contact can exchange encrypted messages with you. Choose Auto or a specific connection inside your chat.'
            : incoming
            ? 'Accept if you recognize this person. Both phones keep their own identity, and your messages stay encrypted.'
            : peer?.confirmedLocal
            ? 'Ask them to open GhostNet and accept your request. No scanning or setup code needed.'
            : 'Send a request. They accept on their phone, and you’re ready to message.'}
        </Text>
        <MeshError />
        {connected ? (
          <Button label={'Message ' + peer?.name} onPress={onChat} />
        ) : (
          <Button
            label={
              busy
                ? 'Connecting…'
                : incoming
                ? 'Accept connection'
                : peer?.confirmedLocal
                ? 'Send request again'
                : 'Connect with ' + (peer?.name ?? 'this phone')
            }
            disabled={!peer?.connected || busy}
            onPress={() => {
              if (peer) act(() => connectContact(peer.id, true));
            }}
          />
        )}
        {incoming ? (
          <Button
            label="Decline request"
            variant="secondary"
            disabled={busy}
            onPress={() => {
              if (peer) act(() => connectContact(peer.id, false));
            }}
          />
        ) : null}
        {peer?.confirmedLocal || connected ? (
          <Button
            label="Remove contact"
            variant="secondary"
            disabled={busy}
            onPress={remove}
          />
        ) : null}
      </View>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Show identity details"
        accessibilityState={{ expanded: details }}
        onPress={() => setDetails(!details)}
        style={styles.detailsButton}
      >
        <View style={styles.flex}>
          <Text style={styles.detailsTitle}>
            {peer?.identityVerified
              ? 'Identity compared on both phones'
              : 'Identity details · optional'}
          </Text>
          <Text style={s.body}>
            {peer?.identityVerified
              ? 'You verified this contact’s identity.'
              : 'For extra assurance, compare in person.'}
          </Text>
        </View>
        <Text style={styles.plus}>{details ? '−' : '+'}</Text>
      </Pressable>
      {details ? (
        <View style={s.panel}>
          <Text style={s.title}>Compare together.</Text>
          <Text style={s.body}>
            Both phones must show exactly the same code. Confirm on each phone
            only after you compare it.
          </Text>
          <Text selectable style={styles.code}>
            {peer?.comparisonCode || 'Reconnect to compare this connection.'}
          </Text>
          <Button
            label="The codes match — verify identity"
            disabled={busy || !peer?.connected || !peer.comparisonCode}
            onPress={() => {
              if (peer)
                act(() => confirmPeer(peer.id, peer.comparisonCode, true));
            }}
          />
          <Text style={s.label}>Saved identity fingerprint</Text>
          <Text selectable style={styles.fingerprint}>
            {peer?.fingerprint ?? 'Not available'}
          </Text>
          <Text style={s.body}>
            Accepting a connection saves this phone’s key. It does not prove who
            owns it. If they recreate their identity, connect and compare again.
          </Text>
        </View>
      ) : null}
    </>
  );
}
const styles = StyleSheet.create({
  person: { alignItems: 'center', paddingVertical: 16, gap: 12 },
  avatar: {
    width: 94,
    height: 94,
    borderRadius: 32,
    backgroundColor: colors.accentSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  name: {
    fontSize: 30,
    lineHeight: 38,
    fontWeight: '600',
    color: colors.text,
    letterSpacing: -0.7,
  },
  presence: { fontSize: 13, lineHeight: 20, color: colors.textMuted },
  detailsButton: {
    minHeight: 72,
    padding: 18,
    borderRadius: 20,
    backgroundColor: colors.surface,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 16,
  },
  flex: { flex: 1, gap: 6 },
  detailsTitle: {
    fontSize: 15,
    lineHeight: 22,
    fontWeight: '600',
    color: colors.accentText,
  },
  plus: { fontSize: 24, color: colors.accentText },
  code: {
    fontFamily: 'monospace',
    color: colors.accentText,
    fontSize: 18,
    lineHeight: 30,
    letterSpacing: 1,
  },
  fingerprint: {
    fontFamily: 'monospace',
    fontSize: 15,
    lineHeight: 25,
    color: colors.text,
  },
});
