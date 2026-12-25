/* Any copyright is dedicated to the Public Domain.
   http://creativecommons.org/publicdomain/zero/1.0/ */

"use strict";

const userAgentID = "a722e448-c481-4c48-aea0-fc411cb7c9ed";

function run_test() {
  do_get_profile();
  setPrefs({ userAgentID, useWebSocket: true });
  run_next_test();
}

// Should not open a connection if the client has no registrations.
add_task(async function test_registration_none() {
  let connections = 0;
  await PushService.init({
    serverURI: "wss://push.example.org/",
    makeWebSocket(uri) {
      connections++;
      return new MockWebSocket(uri, {
        onHello(request) {
          ok(!request.uaid, "An empty database does not reuse the old ID");
          deepEqual(request.broadcasts, {});
          this.serverSendMsg(
            JSON.stringify({
              messageType: "hello",
              status: 200,
              uaid: userAgentID,
              use_webpush: true,
            })
          );
        },
        onRegister({ channelID }) {
          this.serverSendMsg(
            JSON.stringify({
              messageType: "register",
              status: 200,
              channelID,
              pushEndpoint: "https://example.com/endpoint",
            })
          );
        },
      });
    },
  });

  const page = {
    scope: "https://example.net/1",
    originAttributes: "",
  };
  ok(!(await PushService.registration(page)), "No stored subscription");
  equal(connections, 0, "Startup and subscription lookup stay offline");

  const subscription = await PushService.register(page);
  equal(connections, 1, "The first subscription opens the connection");
  equal(subscription.endpoint, "https://example.com/endpoint");
  const stored = await PushService.registration(page);
  equal(stored.endpoint, subscription.endpoint);
  equal(connections, 1, "Looking up a subscription reuses the connection");
});
