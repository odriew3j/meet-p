# Requirements traceability

Every requirement from the course proposal, where it is implemented and how it is checked.
"Auto" = automated test in `tests/`; "Manual" = step of the instructor's fixed scenario (see README, "Manual test").
Status values are honest: bonus items that are not implemented are marked "Not done".

| ID | Type | Status | Implementation | Verification |
|---|---|---|---|---|
| F1.1 | Required | Done | `server.py` `_join`, web login screen | Manual |
| F1.2 | Required | Done | `protocol.normalize_room` (random code), invite link button and `?room=` in `web/index.html` | Auto `test_room_code_is_normalized`; Manual |
| F1.3 | Required | Done | `protocol.normalize_room` | Auto `test_room_code_is_normalized`, `test_invalid_room_code_rejected` |
| F1.4 | Required | Done | `rooms.RoomRegistry.join`, error codes `name_taken`, `room_full`, `invalid_input` | Auto `test_duplicate_name_is_rejected`, `test_room_full_and_cleanup`, `test_invalid_room_code_rejected` |
| F1.5 | Required | Done | `RoomRegistry.leave` | Auto `test_room_full_and_cleanup` |
| F1.6 | Bonus | Not done | Issue in Project board | - |
| F2.1 | Required | Done | `joined` message (members, states, sharer) | Manual |
| F2.2 | Required | Done | `member_joined` | Manual |
| F2.3 | Required | Done | `member_left`, tile removal in client | Auto `test_share_lock_released_when_sharer_disconnects`; Manual |
| F2.4 | Required | Done | token-based replacement in `RoomRegistry.join` | Auto `test_duplicate_name_is_rejected_but_reconnect_allowed` |
| F3.1 | Required | Done | `SignalingServer._relay_media` | Auto `test_media_is_relayed_with_sender_name`; Manual |
| F3.2 | Required | Done | capacity default 8, minimum 4 | Auto `test_room_full_and_cleanup`; `tools/loadgen.py` with 4 bots |
| F3.3 | Required | Done | `startMedia` fallbacks, avatar tile | Manual (deny permission) |
| F3.4 | Required | Done | CSS grid `auto-fit` | Manual |
| F3.5 | Required | Done | self tile uses the local video | Manual |
| F3.6 | Bonus | Not done | - | - |
| F3.7 | Bonus | Done | speaking ring from audio RMS in web client; Android tile highlight | Manual |
| F4.1 | Required | Done | `toggle()` in client | Manual |
| F4.2 | Required | Done | `state` message, label on tile | Manual |
| F5.1 | Required | Done | `chat` handler (sender, `ts`) | Manual |
| F5.2 | Required | Done | `MAX_CHAT` in `protocol.py` | Auto `test_chat_length_cap_and_rate_limit` |
| F5.3 | Required | Done | `textContent` only in the client | Manual: send `<img src=x onerror=alert(1)>` |
| F5.4 | Bonus | Not done | - | - |
| F5.5 | Bonus | Not done | - | - |
| F6.1 | Required | Done | `toggleShare` (getDisplayMedia) | Manual |
| F6.2 | Required | Done | `stopShare`, track `onended` | Manual |
| F6.3 | Required | Done | `room.sharer` lock, error `share_busy` | Auto `test_only_one_screen_share_at_a_time` |
| F6.4 | Bonus | Not done | - | - |
| F7.1 | Required | Done | `leave` message, tracks stopped | Manual |
| F7.2 | Required | Done | WebSocket ping every 10 s, timeout 10 s | Manual (unplug network); capture 3 |
| F7.3 | Required | Done | client `onclose` with exponential backoff and same token | Manual (disable Wi-Fi briefly) |
| F7.4 | Bonus | Not done | - | - |

Basic security (Phase 3): input validation, chat length cap (2000), message rate limit (10 per 5 s), media rate limit (60 frames/s), frame size cap (256 KB). Tests: `test_chat_length_cap_and_rate_limit`, `test_oversized_frame_closes_connection`.

## Before submitting

- [x] Team members' names in README (Group 1: Mohammad Mousavi, Sajjad Hashemi); each member can explain every module
- [ ] Three-device run on HTTPS following `docs/deployment.md`
- [ ] Fixed test scenario completed once from a clean copy of the repository
- [x] Three `.pcap` files in `captures/` (signaling, media, disconnect/reconnect; deliver them with the code)
- [x] Results table in `docs/test-plan.md` filled in (delay/rate measured; loss analysed)
- [x] Bandwidth numbers in `docs/media-model.md` measured (4 bots: up 1.44, down 4.32, server out 17.27 Mbit/s)
- [ ] Screenshots of the analysis in `docs/images/`
- [ ] Open issues for bonus items left open, finished ones closed
