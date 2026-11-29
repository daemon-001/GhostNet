import React, { useState } from 'react';
import { StyleSheet, Text, TextInput, View } from 'react-native';
import { Button } from '../components/Button';
import {
  MeshError,
  messageStatus,
  meshStyles as s,
} from '../components/MeshUI';
import { PageHeading } from '../components/ScreenUI';
import { sendEmergency, utf8Length } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
import { colors } from '../theme/colors';
export function EmergencyScreen({ onBack }: { onBack: () => void }) {
  const snapshot = useMeshStore(state => state.snapshot);
  const act = useMeshStore(state => state.act);
  const busy = useMeshStore(state => state.busy);
  const [text, setText] = useState('');
  const [review, setReview] = useState(false);
  return (
    <>
      <Button label="Back to network" variant="secondary" onPress={onBack} />
      <PageHeading
        eyebrow="A NEARBY CALL FOR ATTENTION"
        title="Reach out, locally."
        detail="Broadcast a short public message to nearby GhostNet phones and relays. It may not reach anyone; delivery is not guaranteed."
      />
      <View style={[s.panel, styles.panel]}>
        <Text style={styles.label}>PUBLIC · NOT ENCRYPTED</Text>
        <Text style={s.body}>
          Anyone who receives this broadcast can read it. GhostNet does not
          attach your location or contacts. Received reports are unverified.
        </Text>
        <TextInput
          accessibilityLabel="Broadcast text"
          value={text}
          onChangeText={value => {
            setText(value);
            setReview(false);
          }}
          maxLength={280}
          multiline
          editable={!busy}
          placeholder="What do people nearby need to know?"
          placeholderTextColor={colors.textMuted}
          style={[s.input, styles.input]}
        />
        <Text style={s.body}>{utf8Length(text)} / 280 bytes</Text>
        <MeshError />
        {(snapshot?.broadcastWaitSeconds ?? 0) > 0 ? (
          <Text accessibilityLiveRegion="polite" style={styles.label}>
            You can broadcast again in {snapshot?.broadcastWaitSeconds}s.
          </Text>
        ) : null}
        {review ? (
          <View style={styles.review}>
            <Text style={s.title}>Send this publicly?</Text>
            <Text style={s.body}>
              Your text will be readable by nearby receivers. It expires after
              one hour. This is not an emergency-service alert.
            </Text>
            <Button
              label={busy ? 'Queuing…' : 'Confirm public broadcast'}
              disabled={busy}
              onPress={async () => {
                if (await act(() => sendEmergency(text))) {
                  setText('');
                  setReview(false);
                }
              }}
            />
            <Button
              label="Keep editing"
              variant="secondary"
              disabled={busy}
              onPress={() => setReview(false)}
            />
          </View>
        ) : (
          <Button
            label="Review broadcast"
            disabled={
              busy ||
              !text.trim() ||
              utf8Length(text) > 280 ||
              !snapshot ||
              snapshot.broadcastWaitSeconds > 0
            }
            onPress={() => setReview(true)}
          />
        )}
      </View>
      <Text accessibilityRole="header" style={s.title}>
        Nearby reports
      </Text>
      {snapshot?.emergencyMuted ? (
        <Text style={s.body}>
          Broadcast display and forwarding are muted. Change this in Network
          controls.
        </Text>
      ) : (
        snapshot?.messages
          .filter(m => m.emergency)
          .slice(0, 50)
          .map(message => (
            <View key={message.id} style={[s.panel, styles.panel]}>
              <Text style={styles.label}>
                {message.outgoing
                  ? `YOUR BROADCAST · ${messageStatus(message.state)}`
                  : 'UNVERIFIED REPORT'}
              </Text>
              <Text style={s.title}>{message.body}</Text>
              <Text selectable style={s.body}>
                {message.sender
                  .slice(0, 32)
                  .toUpperCase()
                  .match(/.{1,4}/g)
                  ?.join(' ')}
              </Text>
              <Text style={s.body}>
                {new Date(message.createdAt).toLocaleString()}
              </Text>
            </View>
          ))
      )}
    </>
  );
}
const styles = StyleSheet.create({
  panel: { borderColor: colors.emergency },
  label: {
    color: colors.emergency,
    fontSize: 12,
    fontWeight: '700',
    lineHeight: 20,
  },
  input: { minHeight: 120 },
  review: { gap: 16 },
});
