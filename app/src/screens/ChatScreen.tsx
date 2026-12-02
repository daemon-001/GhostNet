import React, {
  memo,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  ActivityIndicator,
  Alert,
  FlatList,
  Platform,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { ConnectionPicker } from '../components/ConnectionPicker';
import { GhostMark } from '../components/GhostMark';
import { Icon } from '../components/Icon';
import { FadeIn } from '../components/Motion';
import { Button } from '../components/Button';
import { messageStatus } from '../components/MeshUI';
import { modeLabel } from '../native/connectionModes';
import { acceptHotspotInvite } from '../native/connections';
import {
  connectContact,
  getMessages,
  meshError,
  resendMessage,
  sendMessage,
  utf8Length,
} from '../native/mesh';
import type { MeshMessage } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
import { useConnectionsStore } from '../state/connectionsStore';
import { useChatDrafts } from '../state/chatDrafts';
import { colors } from '../theme/colors';

function sameDay(a: number, b: number) {
  return new Date(a).toDateString() === new Date(b).toDateString();
}
function dayLabel(timestamp: number) {
  const today = new Date();
  if (sameDay(timestamp, today.getTime())) return 'Today';
  today.setDate(today.getDate() - 1);
  if (sameDay(timestamp, today.getTime())) return 'Yesterday';
  return new Date(timestamp).toLocaleDateString(undefined, {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
  });
}
function compactState(state: string) {
  return (
    (
      {
        QUEUED: 'Queued',
        SENT_TO_PEER: 'Sent',
        RELAYED: 'Relayed',
        DELIVERED: 'Delivered',
        FAILED: 'Failed',
        EXPIRED: 'Expired',
      } as Record<string, string>
    )[state] ?? ''
  );
}
type BubbleProps = {
  message: MeshMessage;
  day: string;
  grouped: boolean;
  onRetry: (id: string) => void;
  busy: boolean;
};
const MessageBubble = memo(
  function BubbleContent({
    message,
    day,
    grouped,
    onRetry,
    busy,
  }: BubbleProps) {
    const fresh = useRef(Date.now() - message.createdAt < 4000).current;
    const failed =
      message.outgoing && ['FAILED', 'EXPIRED'].includes(message.state);
    const timestamp = new Date(message.createdAt).toLocaleTimeString(
      undefined,
      { hour: 'numeric', minute: '2-digit' },
    );
    const content = (
      <View style={styles.item}>
        {day ? (
          <View style={styles.dateRow}>
            <View style={styles.dateRule} />
            <Text style={styles.date}>{day}</Text>
            <View style={styles.dateRule} />
          </View>
        ) : null}
        <View
          style={[
            styles.bubble,
            message.outgoing ? styles.own : styles.theirs,
            grouped ? styles.grouped : styles.newGroup,
          ]}
        >
          <Text selectable style={styles.messageText}>
            {message.body}
          </Text>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={
              'Message details: ' +
              timestamp +
              (message.outgoing ? ', ' + messageStatus(message.state) : '')
            }
            onPress={() =>
              Alert.alert(
                'Message details',
                new Date(message.createdAt).toLocaleString() +
                  '\n' +
                  (message.outgoing
                    ? messageStatus(message.state) + '\n'
                    : 'Received\n') +
                  (message.connectionMode
                    ? 'Connection: ' + modeLabel(message.connectionMode)
                    : 'Connection was not recorded for this earlier message.'),
              )
            }
            style={styles.metadata}
            hitSlop={{ top: 8, bottom: 8, left: 4, right: 4 }}
          >
            <Text style={styles.time}>{timestamp}</Text>
            {message.outgoing ? (
              <Text
                style={[
                  styles.delivery,
                  message.state === 'DELIVERED' ? styles.delivered : null,
                  failed ? styles.failure : null,
                ]}
              >
                {message.state === 'DELIVERED'
                  ? '✓✓'
                  : compactState(message.state)}
              </Text>
            ) : null}
          </Pressable>
          {failed ? (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="Retry message"
              disabled={busy}
              onPress={() => onRetry(message.id)}
              style={styles.retry}
            >
              <Text style={styles.retryText}>Try again</Text>
              <Icon name="arrow" color={colors.accentText} />
            </Pressable>
          ) : null}
        </View>
      </View>
    );
    return fresh ? <FadeIn distance={8}>{content}</FadeIn> : content;
  },
  (before, after) =>
    before.message.id === after.message.id &&
    before.message.body === after.message.body &&
    before.message.state === after.message.state &&
    before.message.connectionMode === after.message.connectionMode &&
    before.message.createdAt === after.message.createdAt &&
    before.message.outgoing === after.message.outgoing &&
    before.day === after.day &&
    before.grouped === after.grouped &&
    before.busy === after.busy &&
    before.onRetry === after.onRetry,
);

export function ChatScreen({
  peerId,
  onBack,
  onPair,
}: {
  peerId: string;
  onBack: () => void;
  onPair: () => void;
}) {
  const snapshot = useMeshStore(state => state.snapshot);
  const busy = useMeshStore(state => state.busy);
  const error = useMeshStore(
    state => state.errorCode ?? state.snapshot?.errorCode,
  );
  const act = useMeshStore(state => state.act);
  const clearError = useMeshStore(state => state.clearError);
  const connectionAct = useConnectionsStore(state => state.act);
  const offers = useConnectionsStore(state => state.snapshot?.hotspotOffers);
  const text = useChatDrafts(state => state.drafts[peerId] ?? '');
  const setDraft = useChatDrafts(state => state.setDraft);
  const [picker, setPicker] = useState(false);
  const [history, setHistory] = useState<MeshMessage[]>([]);
  const [cursor, setCursor] = useState('');
  const [historyBusy, setHistoryBusy] = useState(false);
  const [historyError, setHistoryError] = useState(false);
  const mounted = useRef(true);
  const pagePending = useRef(false);
  const list = useRef<FlatList<MeshMessage>>(null);
  const peer = snapshot?.peers.find(person => person.id === peerId);
  const isContact = peer?.trust === 'TRUSTED';
  const bytes = utf8Length(text);
  const messages = useMemo(
    () =>
      [
        ...new Map(
          [
            ...history,
            ...(snapshot?.messages.filter(
              message => message.peerId === peerId && !message.emergency,
            ) ?? []),
          ].map(message => [message.sender + ':' + message.id, message]),
        ).values(),
      ].sort(
        (a, b) =>
          b.createdAt - a.createdAt ||
          (b.sender + ':' + b.id).localeCompare(a.sender + ':' + a.id),
      ),
    [history, snapshot?.messages, peerId],
  );
  useEffect(() => {
    mounted.current = true;
    getMessages(peerId)
      .then(page => {
        if (mounted.current) {
          setHistory(page.messages);
          setCursor(page.nextCursor);
        }
      })
      .catch(() => {
        if (mounted.current) setHistoryError(true);
      });
    return () => {
      mounted.current = false;
    };
  }, [peerId]);
  const older = useCallback(async () => {
    if (pagePending.current) return;
    pagePending.current = true;
    setHistoryBusy(true);
    setHistoryError(false);
    try {
      const page = await getMessages(peerId, cursor);
      if (mounted.current) {
        setHistory(current => [...current, ...page.messages]);
        setCursor(page.nextCursor);
      }
    } catch {
      if (mounted.current) setHistoryError(true);
    } finally {
      pagePending.current = false;
      if (mounted.current) setHistoryBusy(false);
    }
  }, [cursor, peerId]);
  const retry = useCallback(
    (id: string) => {
      act(() => resendMessage(id));
    },
    [act],
  );
  const renderMessage = useCallback(
    ({ item, index }: { item: MeshMessage; index: number }) => {
      const previous = messages[index + 1];
      const day =
        !previous || !sameDay(previous.createdAt, item.createdAt)
          ? dayLabel(item.createdAt)
          : '';
      const grouped =
        !!previous &&
        !day &&
        previous.sender === item.sender &&
        item.createdAt - previous.createdAt < 180_000;
      return (
        <MessageBubble
          message={item}
          day={day}
          grouped={grouped}
          onRetry={retry}
          busy={busy}
        />
      );
    },
    [messages, busy, retry],
  );
  async function send() {
    const original = text;
    if (await act(() => sendMessage(peerId, original))) {
      if (useChatDrafts.getState().drafts[peerId] === original)
        setDraft(peerId, '');
      list.current?.scrollToOffset({ offset: 0, animated: true });
    }
  }
  const state = peer?.connectionState;
  const online = state === 'CONNECTED';
  const current = peer?.selectedMode
    ? modeLabel(peer.selectedMode)
    : peer?.preference && peer.preference !== 'AUTO'
    ? modeLabel(peer.preference)
    : 'Waiting';
  const connectionLabel =
    (peer?.preference === 'AUTO' ? 'Auto · ' : '') + current;
  return (
    <View style={styles.screen}>
      <View style={styles.toolbar}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Back to conversations"
          onPress={onBack}
          style={styles.back}
        >
          <View style={styles.backArrow} />
        </Pressable>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="View contact details"
          onPress={onPair}
          style={styles.person}
        >
          <View style={styles.avatar}>
            <Text style={styles.initial}>
              {Array.from(peer?.name ?? 'G')[0].toUpperCase()}
            </Text>
          </View>
          <View style={styles.personText}>
            <Text
              numberOfLines={1}
              accessibilityRole="header"
              style={styles.name}
            >
              {peer?.name ?? 'Conversation'}
            </Text>
            <Text style={styles.subtitle}>
              {isContact
                ? peer?.identityVerified
                  ? 'Identity verified'
                  : 'Saved contact'
                : peer?.confirmedLocal
                ? 'Connection requested'
                : 'New connection'}
            </Text>
          </View>
        </Pressable>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Choose chat connection"
          accessibilityState={{ expanded: picker }}
          onPress={() => setPicker(true)}
          style={styles.connection}
        >
          <View style={[styles.dot, online ? styles.onlineDot : null]} />
          <Text numberOfLines={1} style={styles.connectionText}>
            {connectionLabel}
          </Text>
          <View style={styles.downArrow} />
        </Pressable>
      </View>
      {state === 'PREFERENCE_CONFLICT' ||
      state === 'WAITING_FOR_MODE' ||
      state === 'NEGOTIATING' ? (
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Resolve chat connection"
          onPress={() => setPicker(true)}
          style={styles.notice}
        >
          <Text style={styles.noticeText}>
            {state === 'PREFERENCE_CONFLICT'
              ? 'Your connection choices differ. Tap to agree on a mode.'
              : state === 'NEGOTIATING'
              ? 'Agreeing on this connection…'
              : 'Waiting for ' +
                modeLabel(
                  peer?.preference !== 'AUTO'
                    ? peer?.preference ?? ''
                    : peer?.remotePreference ?? '',
                ) +
                '. Your messages stay queued.'}
          </Text>
        </Pressable>
      ) : null}
      {!isContact ? (
        <View style={styles.contactNotice}>
          <View style={styles.flex}>
            <Text style={styles.noticeTitle}>
              {peer?.confirmedRemote && !peer?.confirmedLocal
                ? peer.name + ' wants to connect'
                : peer?.confirmedLocal
                ? 'Waiting for ' + peer?.name + ' to accept'
                : 'Connect before your first message'}
            </Text>
            <Text style={styles.noticeDetail}>
              Accept people you recognize. You can compare identity details
              later.
            </Text>
          </View>
          {!peer?.confirmedLocal && peer?.connected ? (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel={
                peer.confirmedRemote
                  ? 'Accept connection'
                  : 'Request connection'
              }
              disabled={busy}
              onPress={() => act(() => connectContact(peer.id, true))}
              style={styles.accept}
            >
              <Text style={styles.acceptText}>
                {peer.confirmedRemote ? 'Accept' : 'Connect'}
              </Text>
            </Pressable>
          ) : null}
        </View>
      ) : null}
      {offers?.includes(peerId) ? (
        <View style={styles.contactNotice}>
          <Text style={[styles.noticeDetail, styles.flex]}>
            {peer?.name} invited you to their hotspot.
          </Text>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="Join contact hotspot"
            onPress={() => connectionAct(() => acceptHotspotInvite(peerId))}
            style={styles.accept}
          >
            <Text style={styles.acceptText}>Join</Text>
          </Pressable>
        </View>
      ) : null}
      <FlatList
        ref={list}
        inverted
        data={messages}
        renderItem={renderMessage}
        keyExtractor={message => message.sender + ':' + message.id}
        contentContainerStyle={[
          styles.messages,
          messages.length === 0 ? styles.emptyContainer : null,
        ]}
        keyboardShouldPersistTaps="handled"
        keyboardDismissMode="on-drag"
        initialNumToRender={20}
        maxToRenderPerBatch={15}
        windowSize={9}
        onEndReached={cursor && !historyError ? older : undefined}
        onEndReachedThreshold={0.3}
        ListFooterComponent={
          historyBusy ? (
            <ActivityIndicator
              accessibilityLabel="Loading earlier messages"
              color={colors.accentText}
              style={styles.historySpinner}
            />
          ) : historyError ? (
            <View style={styles.historyRetry}>
              <Button
                label="Retry loading earlier messages"
                variant="secondary"
                onPress={older}
              />
            </View>
          ) : undefined
        }
        ListEmptyComponent={
          <View style={styles.empty}>
            <GhostMark size={52} dim />
            <Text style={styles.emptyTitle}>Start with a hello.</Text>
            <Text style={styles.emptyText}>
              Your conversation lives here. Messages are encrypted for this
              phone and can wait for a connection.
            </Text>
          </View>
        }
      />
      {error ? (
        <View style={styles.errorRow}>
          <Text accessibilityLiveRegion="polite" style={styles.errorText}>
            {meshError(error)}
          </Text>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="Dismiss chat error"
            onPress={clearError}
            style={styles.errorClose}
          >
            <Icon name="close" color={colors.errorText} />
          </Pressable>
        </View>
      ) : null}
      <View style={styles.composer}>
        <View style={styles.composeRow}>
          <TextInput
            accessibilityLabel="Message"
            value={text}
            onChangeText={value => setDraft(peerId, value)}
            multiline
            maxLength={2000}
            placeholder={
              isContact
                ? 'Message ' + (peer?.name ?? '') + '…'
                : 'Write a message…'
            }
            placeholderTextColor={colors.textMuted}
            style={styles.input}
            textAlignVertical="center"
            autoCorrect
          />
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="Send message"
            accessibilityState={{
              disabled: busy || !text.trim() || bytes > 1000 || !isContact,
            }}
            disabled={busy || !text.trim() || bytes > 1000 || !isContact}
            onPress={send}
            style={({ pressed }) => [
              styles.send,
              busy || !text.trim() || bytes > 1000 || !isContact
                ? styles.disabled
                : null,
              pressed ? styles.pressed : null,
            ]}
          >
            {busy ? (
              <ActivityIndicator size="small" color={colors.onAccent} />
            ) : (
              <Icon name="arrow" color={colors.onAccent} />
            )}
          </Pressable>
        </View>
        {bytes > 800 ? (
          <Text
            accessibilityLiveRegion="polite"
            style={[styles.limit, bytes > 1000 ? styles.failure : null]}
          >
            {bytes > 1000 ? 'Message is too long · ' : ''}
            {bytes} / 1,000 bytes
          </Text>
        ) : null}
        <View style={styles.privacy}>
          <View style={styles.privacyDot} />
          <Text style={styles.privacyText}>End-to-end encrypted</Text>
          {!online && isContact ? (
            <Text style={styles.queueHint}>· Sends when a route is ready</Text>
          ) : null}
        </View>
      </View>
      <ConnectionPicker
        peer={peer}
        visible={picker}
        onClose={() => setPicker(false)}
      />
    </View>
  );
}
const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.background },
  toolbar: {
    paddingHorizontal: 12,
    paddingVertical: 10,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    borderBottomWidth: 1,
    borderColor: colors.border,
    minHeight: 78,
  },
  back: {
    width: 44,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  backArrow: {
    width: 11,
    height: 11,
    borderLeftWidth: 2,
    borderBottomWidth: 2,
    borderColor: colors.accentText,
    transform: [{ rotate: '45deg' }],
  },
  person: {
    flex: 1,
    flexDirection: 'row',
    gap: 10,
    alignItems: 'center',
    minHeight: 48,
  },
  personText: { flex: 1, gap: 4 },
  avatar: {
    width: 42,
    height: 42,
    borderRadius: 15,
    backgroundColor: colors.accentSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  initial: { color: colors.accentText, fontSize: 19, fontWeight: '600' },
  name: {
    color: colors.text,
    fontSize: 18,
    fontWeight: '600',
    letterSpacing: -0.3,
  },
  subtitle: { color: colors.textMuted, fontSize: 12 },
  connection: {
    maxWidth: '44%',
    minHeight: 44,
    paddingHorizontal: 10,
    gap: 6,
    flexDirection: 'row',
    alignItems: 'center',
    backgroundColor: colors.surface,
    borderRadius: 14,
  },
  connectionText: {
    color: colors.accentText,
    fontSize: 12,
    fontWeight: '600',
    flexShrink: 1,
  },
  dot: {
    width: 6,
    height: 6,
    borderRadius: 3,
    backgroundColor: colors.textMuted,
  },
  onlineDot: { backgroundColor: colors.success },
  downArrow: {
    width: 5,
    height: 5,
    borderRightWidth: 1.5,
    borderBottomWidth: 1.5,
    borderColor: colors.accentText,
    transform: [{ rotate: '45deg' }],
    marginLeft: 2,
    marginBottom: 3,
  },
  notice: {
    paddingHorizontal: 18,
    paddingVertical: 11,
    backgroundColor: colors.surfaceRaised,
  },
  noticeText: { color: colors.accentText, fontSize: 13, lineHeight: 20 },
  contactNotice: {
    padding: 16,
    backgroundColor: colors.surface,
    flexDirection: 'row',
    gap: 12,
    alignItems: 'center',
  },
  flex: { flex: 1 },
  noticeTitle: {
    color: colors.text,
    fontSize: 14,
    fontWeight: '600',
    marginBottom: 4,
  },
  noticeDetail: { color: colors.textMuted, fontSize: 12, lineHeight: 19 },
  accept: {
    minHeight: 44,
    minWidth: 68,
    padding: 12,
    borderRadius: 14,
    backgroundColor: colors.accent,
    justifyContent: 'center',
    alignItems: 'center',
  },
  acceptText: { color: colors.onAccent, fontSize: 13, fontWeight: '600' },
  messages: { paddingHorizontal: 16, paddingTop: 12, paddingBottom: 16 },
  emptyContainer: { flexGrow: 1, justifyContent: 'center' },
  item: { width: '100%' },
  bubble: {
    maxWidth: '84%',
    paddingHorizontal: 14,
    paddingTop: 10,
    paddingBottom: 7,
    borderRadius: 19,
  },
  own: {
    alignSelf: 'flex-end',
    backgroundColor: colors.accentSoft,
    borderBottomRightRadius: 5,
  },
  theirs: {
    alignSelf: 'flex-start',
    backgroundColor: colors.surface,
    borderBottomLeftRadius: 5,
  },
  grouped: { marginTop: 4 },
  newGroup: { marginTop: 13 },
  messageText: { color: colors.text, fontSize: 16, lineHeight: 23 },
  metadata: {
    flexDirection: 'row',
    alignItems: 'center',
    alignSelf: 'flex-end',
    gap: 7,
    paddingTop: 5,
    minHeight: 22,
  },
  time: { color: colors.textMuted, fontSize: 11, lineHeight: 16 },
  delivery: { color: colors.textMuted, fontSize: 11, lineHeight: 16 },
  delivered: {
    color: colors.accentText,
    fontSize: 13,
    letterSpacing: -3,
    paddingRight: 2,
  },
  failure: { color: colors.errorText },
  dateRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingVertical: 18,
    justifyContent: 'center',
  },
  dateRule: { height: 1, width: 24, backgroundColor: colors.border },
  date: { color: colors.textMuted, fontSize: 12, fontWeight: '500' },
  retry: {
    minHeight: 44,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 16,
  },
  retryText: { color: colors.accentText, fontSize: 13, fontWeight: '600' },
  empty: {
    alignItems: 'center',
    gap: 14,
    paddingHorizontal: 32,
    paddingVertical: 48,
    // Undo the inverted FlatList transform; React Native flips both axes on Android.
    transform: Platform.OS === 'android' ? [{ scale: -1 }] : [{ scaleY: -1 }],
  },
  emptyTitle: { color: colors.text, fontSize: 19, fontWeight: '600' },
  emptyText: {
    color: colors.textMuted,
    fontSize: 14,
    lineHeight: 23,
    textAlign: 'center',
  },
  historySpinner: { padding: 20 },
  historyRetry: { paddingVertical: 12 },
  errorRow: {
    paddingHorizontal: 16,
    paddingVertical: 8,
    backgroundColor: colors.surface,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  errorText: { color: colors.errorText, fontSize: 13, lineHeight: 20, flex: 1 },
  errorClose: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  composer: {
    paddingHorizontal: 14,
    paddingTop: 12,
    paddingBottom: 8,
    borderTopWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.background,
  },
  composeRow: { flexDirection: 'row', alignItems: 'flex-end', gap: 10 },
  input: {
    flex: 1,
    minHeight: 50,
    maxHeight: 130,
    paddingHorizontal: 17,
    paddingVertical: 12,
    borderRadius: 23,
    backgroundColor: colors.surface,
    color: colors.text,
    fontSize: 16,
    lineHeight: 23,
  },
  send: {
    width: 50,
    height: 50,
    borderRadius: 19,
    backgroundColor: colors.accent,
    alignItems: 'center',
    justifyContent: 'center',
  },
  privacy: {
    flexDirection: 'row',
    justifyContent: 'center',
    alignItems: 'center',
    gap: 5,
    paddingTop: 9,
    paddingBottom: 3,
    flexWrap: 'wrap',
  },
  privacyDot: {
    width: 4,
    height: 4,
    borderRadius: 2,
    backgroundColor: colors.textMuted,
  },
  privacyText: { color: colors.textMuted, fontSize: 11, lineHeight: 16 },
  queueHint: { color: colors.textMuted, fontSize: 11, lineHeight: 16 },
  limit: {
    color: colors.textMuted,
    fontSize: 12,
    textAlign: 'right',
    paddingTop: 6,
  },
  disabled: { opacity: 0.4 },
  pressed: { opacity: 0.7 },
});
