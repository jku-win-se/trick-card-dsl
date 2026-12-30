/**
 * Frontend JavaScript for TrickCardDSL Zwanzigerrufen Interactive Henshin Simulator.
 * Polls or updates game state, renders card table, hands, trick, and phase-gated actions.
 */

(function () {
  'use strict';

  let currentGameState = null;
  let currentActions = [];
  let currentPhase = 'SETUP';

  // DOM Elements
  const phaseBadge = document.getElementById('phaseBadge');
  const stepBadge = document.getElementById('stepBadge');
  const roundBadge = document.getElementById('roundBadge');
  const doubledBadge = document.getElementById('doubledBadge');
  const undoCountSpan = document.getElementById('undoCount');
  const scoreChips = document.getElementById('scoreChips');

  const trickNum = document.getElementById('trickNum');
  const ledSuit = document.getElementById('ledSuit');
  const trickStatus = document.getElementById('trickStatus');
  const trickCardNorth = document.getElementById('trickCardNorth');
  const trickCardEast = document.getElementById('trickCardEast');
  const trickCardSouth = document.getElementById('trickCardSouth');
  const trickCardWest = document.getElementById('trickCardWest');

  const valContract = document.getElementById('valContract');
  const valHighBid = document.getElementById('valHighBid');
  const valMultiplier = document.getElementById('valMultiplier');
  const valAnnouncements = document.getElementById('valAnnouncements');

  const btnToggleCenterView = document.getElementById('btnToggleCenterView');
  const roundScorePanel = document.getElementById('roundScorePanel');
  const scoreTeamsSummary = document.getElementById('scoreTeamsSummary');
  const scoreBonusesSummary = document.getElementById('scoreBonusesSummary');
  const scoreResultsSummary = document.getElementById('scoreResultsSummary');
  let showingScores = false;
  let lastPhase = null;

  const actionGroups = document.getElementById('actionGroups');
  const actionPhaseIndicator = document.getElementById('actionPhaseIndicator');
  const historyList = document.getElementById('historyList');
  const historyCount = document.getElementById('historyCount');

  const btnFilterMain = document.getElementById('btnFilterMain');
  const btnFilterAdvanced = document.getElementById('btnFilterAdvanced');
  const doubledRoundBanner = document.getElementById('doubledRoundBanner');
  const doubledRoundReason = document.getElementById('doubledRoundReason');
  let showAdvancedRules = false;

  // Controls
  const btnNew = document.getElementById('btnNew');
  const btnUndo = document.getElementById('btnUndo');
  const btnLoadModal = document.getElementById('btnLoadModal');
  const btnSave = document.getElementById('btnSave');
  const btnRefresh = document.getElementById('btnRefresh');

  // Modal
  const scenarioModal = document.getElementById('scenarioModal');
  const btnCloseModal = document.getElementById('btnCloseModal');
  const btnCustomLoad = document.getElementById('btnCustomLoad');
  const customPathInput = document.getElementById('customPathInput');

  // --- API Calls ---

  async function fetchState() {
    try {
      const res = await fetch('api/state');
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      currentGameState = data;
      currentPhase = data.phase || 'SETUP';
      renderState(data);
    } catch (err) {
      console.error('Failed to fetch state:', err);
    }
  }

  async function fetchActions() {
    try {
      const res = await fetch('api/actions');
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      currentActions = data.actions || [];
      undoCountSpan.textContent = data.undoCount || 0;
      renderActions(data.actions || [], data.phase);
    } catch (err) {
      console.error('Failed to fetch actions:', err);
    }
  }

  async function refreshAll() {
    await fetchState();
    await fetchActions();
    window.__stateVersion = (window.__stateVersion || 0) + 1;
  }

  async function applyAction(actionId, params = null) {
    try {
      const payload = { actionId };
      if (params && Object.keys(params).length > 0) {
        payload.params = params;
      }
      const res = await fetch('api/apply', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
      const data = await res.json();
      if (!res.ok || !data.success) {
        alert('Could not apply action: ' + (data.error || 'Rule not applicable in current state'));
      }
      await refreshAll();
    } catch (err) {
      alert('Error applying action: ' + err.message);
    }
  }

  async function undoLast() {
    try {
      const res = await fetch('api/undo', { method: 'POST' });
      const data = await res.json();
      if (!data.success) {
        alert('Cannot undo: undo stack is empty');
      }
      await refreshAll();
    } catch (err) {
      alert('Undo failed: ' + err.message);
    }
  }

  async function resetNew() {
    if (!confirm('Reset to fresh match state? All current round data will be cleared.')) return;
    try {
      const res = await fetch('api/new', { method: 'POST' });
      const data = await res.json();
      if (data.success) {
        await refreshAll();
      }
    } catch (err) {
      alert('Failed to reset: ' + err.message);
    }
  }

  async function loadScenario(path) {
    try {
      const res = await fetch('api/load', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ path })
      });
      const data = await res.json();
      if (!data.success) {
        alert('Failed to load: ' + (data.error || 'Unknown error'));
        return;
      }
      scenarioModal.classList.add('hidden');
      await refreshAll();
    } catch (err) {
      alert('Load request failed: ' + err.message);
    }
  }

  async function saveScenario() {
    const defaultName = 'TrickCardDSL_state_' + Date.now() + '.xmi';
    const filename = prompt('Enter filename to save XMI:', defaultName);
    if (!filename) return;

    try {
      const res = await fetch('api/save', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ path: filename })
      });
      const data = await res.json();
      if (data.success) {
        alert('Game saved successfully to:\n' + data.savedPath);
      } else {
        alert('Save failed: ' + data.error);
      }
    } catch (err) {
      alert('Save request failed: ' + err.message);
    }
  }

  // --- Rendering ---

  function renderState(state) {
    if (!state) return;

    // Header Badges
    const phase = state.phase || 'SETUP';
    phaseBadge.textContent = phase;
    phaseBadge.className = 'phase-badge phase-' + phase;
    actionPhaseIndicator.textContent = 'Phase: ' + phase;

    const round = state.round;
    if (round) {
      stepBadge.textContent = round.stepName || round.phaseName || 'In Progress';
      roundBadge.textContent = 'Round ' + (round.number || 1);
      if (round.isDoubled) {
        doubledBadge.classList.remove('hidden');
      } else {
        doubledBadge.classList.add('hidden');
      }
    } else {
      stepBadge.textContent = 'Uninitialized';
      roundBadge.textContent = 'Round 0';
      doubledBadge.classList.add('hidden');
    }

    if (doubledRoundBanner && doubledRoundReason) {
      if (round && round.isDoubled) {
        doubledRoundBanner.classList.remove('hidden');
        doubledRoundReason.textContent = state.doubleRoundReason || 'Doubled round active (stakes \u00D7 2)';
      } else {
        doubledRoundBanner.classList.add('hidden');
      }
    }

    // Scoreboard Chips
    scoreChips.innerHTML = '';
    const matchPlayers = state.matchPlayers || [];
    matchPlayers.forEach(mp => {
      const chip = document.createElement('div');
      chip.className = 'score-chip';
      const valClass = mp.score < 0 ? 'p-val neg' : 'p-val';
      chip.innerHTML = `<span class="p-name">${escapeHtml(mp.name)}:</span><span class="${valClass}">${mp.score > 0 ? '+' + mp.score : mp.score}</span>`;
      scoreChips.appendChild(chip);
    });

    // Render Seats
    const players = state.players || [];
    players.forEach(p => {
      renderSeat(p);
    });

    // Render Center Trick
    renderTrick(round ? round.currentTrick : null, round);

    // Render Contract & Announcements
    renderContractSummary(round);

    // Render Round Score Breakdown
    renderRoundScoreBreakdown(state, round);

    // Render History
    renderHistory(state.history || []);
  }

  function renderSeat(player) {
    const seatId = 'seat' + capitalize(player.seat);
    const seatEl = document.getElementById(seatId);
    if (!seatEl) return;

    if (player.isActive) {
      seatEl.classList.add('active-turn');
    } else {
      seatEl.classList.remove('active-turn');
    }

    const nameEl = seatEl.querySelector('.player-name');
    nameEl.textContent = player.name;

    const dealerEl = seatEl.querySelector('.dealer-tag');
    if (player.isDealer) {
      dealerEl.classList.remove('hidden');
    } else {
      dealerEl.classList.add('hidden');
    }

    const teamEl = seatEl.querySelector('.team-tag');
    if (player.team) {
      teamEl.textContent = player.team;
      teamEl.className = 'team-tag ' + getTeamClass(player.team);
      teamEl.style.display = 'inline-block';
    } else {
      teamEl.style.display = 'none';
    }

    const tricksEl = seatEl.querySelector('.tricks-tag');
    const tricksCount = player.tricksWon || 0;
    const ptsCount = player.capturedPoints || 0;
    tricksEl.textContent = `${tricksCount} tricks · ${ptsCount} pts`;

    // Render Hand
    const handContainer = seatEl.querySelector('.hand-cards');
    handContainer.innerHTML = '';

    const cards = player.hand || [];
    // Sort cards: Tarocks (high to low), then Suits (King, Queen, Knight, Jack, pips)
    cards.sort(compareCards);

    cards.forEach(card => {
      const cardEl = createCardElement(card, player);
      handContainer.appendChild(cardEl);
    });
  }

  function compareCards(a, b) {
    const aIsTarock = (a.suit || '').toLowerCase() === 'tarock';
    const bIsTarock = (b.suit || '').toLowerCase() === 'tarock';

    if (aIsTarock && !bIsTarock) return -1;
    if (!aIsTarock && bIsTarock) return 1;

    if (aIsTarock && bIsTarock) {
      return (b.trickOrder || 0) - (a.trickOrder || 0);
    }

    // Different regular suits
    const suitOrder = { 'Spades': 1, 'Hearts': 2, 'Diamonds': 3, 'Clubs': 4 };
    const sA = suitOrder[a.suit] || 99;
    const sB = suitOrder[b.suit] || 99;
    if (sA !== sB) return sA - sB;

    return (b.trickOrder || 0) - (a.trickOrder || 0);
  }

  function createCardElement(card, player) {
    const el = document.createElement('div');
    const suitName = card.suit || 'Tarock';
    const suitClass = 'suit-' + suitName.toLowerCase();
    el.className = `card-item ${suitClass}`;

    const symbol = getSuitSymbol(suitName);
    const shortRank = getShortRank(card.name, suitName);

    el.innerHTML = `
      <div class="card-corner">
        <span class="card-rank">${escapeHtml(shortRank)}</span>
        <span class="card-suit-symbol">${symbol}</span>
      </div>
      <div class="card-center">${symbol}</div>
      <div class="card-pts">${card.points ? card.points + 'p' : ''}</div>
    `;

    // Check if playable by active player
    if (player.isActive && currentActions.length > 0) {
      const cardActions = currentActions.filter(act => {
        if (!act.cardName) {
          return act.label && act.label.includes(card.name);
        }
        if (act.cardName !== card.name) return false;
        if (act.suitName && card.suit) {
          return act.suitName.toLowerCase() === card.suit.toLowerCase();
        }
        return true;
      });
      // Prefer standard lead/follow over specific variants when both match
      const matchingAction = cardActions.find(a => a.ruleName && a.ruleName.includes('Standard')) || cardActions[0];
      if (matchingAction) {
        el.classList.add('playable');
        el.title = `Click to play: ${matchingAction.label}`;
        el.addEventListener('click', () => {
          applyAction(matchingAction.id, matchingAction.params);
        });
      }
    }

    return el;
  }

  function renderTrick(trick, round) {
    [trickCardNorth, trickCardEast, trickCardSouth, trickCardWest].forEach(slot => {
      slot.innerHTML = '';
    });

    if (!trick) {
      trickNum.textContent = 'Trick \u2014';
      ledSuit.textContent = 'Led Suit: \u2014';
      if (!round) {
        trickStatus.textContent = 'Waiting to initialize round & deal cards...';
      } else if (round.settled) {
        trickStatus.textContent = 'Round settled.';
      } else if (!round.phaseName) {
        const deckCnt = typeof round.deckCardCount === 'number' ? round.deckCardCount : 0;
        const dealtCnt = typeof round.dealtCardCount === 'number' ? round.dealtCardCount : 0;
        const nextName = round.activePlayer && round.activePlayer.name ? round.activePlayer.name : 'Forehand';
        if (deckCnt === 0 && dealtCnt === 0) {
          trickStatus.textContent = `Round ${round.number || 1} initialized (Deck: 0 / 40 cards). Run Step 2 to instantiate the 40-card deck.`;
        } else if (dealtCnt === 0 && deckCnt > 0) {
          trickStatus.textContent = `Deck ready (${deckCnt} / 40 cards in deck). Run Step 3 to deal cards into player hands!`;
        } else if (dealtCnt < 40) {
          trickStatus.textContent = `Dealing in progress: ${dealtCnt} / 40 cards dealt to hands (${deckCnt} remaining in deck). Next receiver: ${nextName}.`;
        } else {
          trickStatus.textContent = 'All 40 cards dealt (10 per player). Ready to Start Bidding Phase.';
        }
      } else {
        trickStatus.textContent = 'No active trick.';
      }
      return;
    }

    trickNum.textContent = `Trick ${trick.number || 1} / 10`;
    ledSuit.textContent = trick.ledSuit ? `Led Suit: ${trick.ledSuit}` : 'Led Suit: &mdash;';

    const played = trick.playedCards || [];
    played.forEach(pc => {
      const slot = getTrickSlot(pc.seat);
      if (slot) {
        const cardMock = {
          name: pc.cardName,
          suit: pc.suit,
          points: pc.points,
          trickOrder: pc.trickOrder
        };
        const cEl = createCardElement(cardMock, { isActive: false });
        cEl.style.margin = '0';
        slot.appendChild(cEl);
      }
    });

    if (trick.resolved) {
      const winnerName = trick.winner ? trick.winner.name : 'Unknown';
      trickStatus.textContent = `Trick resolved! Won by ${winnerName}.`;
    } else if (played.length === 0) {
      const leaderName = trick.leader ? trick.leader.name : 'Leader';
      trickStatus.textContent = `${leaderName} leads the trick.`;
    } else {
      const activeP = round && round.activePlayer ? round.activePlayer.name : 'Next player';
      trickStatus.textContent = `Waiting for ${activeP} to follow...`;
    }
  }

  function getTrickSlot(seat) {
    if (!seat) return null;
    switch (seat.toLowerCase()) {
      case 'north': return trickCardNorth;
      case 'east': return trickCardEast;
      case 'south': return trickCardSouth;
      case 'west': return trickCardWest;
      default: return null;
    }
  }

  function renderContractSummary(round) {
    if (!round) {
      valContract.textContent = 'None';
      valHighBid.textContent = '—';
      valMultiplier.textContent = '1x';
      valAnnouncements.textContent = 'None';
      return;
    }

    if (round.winningBid) {
      const wb = round.winningBid;
      const cName = wb.contractName || wb.contract || 'Call';
      const pName = wb.playerName ? ` (${wb.playerName})` : '';
      const calledName = wb.calledCardName || wb.calledCard;
      const called = calledName ? ` [Calling ${calledName}]` : '';
      valContract.textContent = `${cName}${called}${pName}`;
    } else {
      valContract.textContent = 'Auction Open';
    }

    if (round.highBid) {
      const highContract = round.highBid.contractName || round.highBid.contract || 'Bid';
      valHighBid.textContent = `${highContract} by ${round.highBid.playerName || 'Player'}`;
    } else {
      valHighBid.textContent = '—';
    }

    valMultiplier.textContent = round.multiplierDescription || (round.isDoubled ? '2x (Doubled Round)' : '1x (Normal)');

    const ann = round.announcements || [];
    if (ann.length > 0) {
      valAnnouncements.textContent = ann.map(a => {
        if (a.response && a.bonus) {
          return `${a.response} on ${a.bonus} (${a.allegiance || ''})`;
        } else if (a.response) {
          return `${a.response} on Game (${a.allegiance || ''})`;
        } else if (a.bonus) {
          return `${a.bonus} (${a.allegiance || ''})`;
        }
        return 'Announcement';
      }).join(', ');
    } else {
      valAnnouncements.textContent = 'None';
    }
  }

  function renderRoundScoreBreakdown(state, round) {
    if (!roundScorePanel) return;
    const isScoring = state.phase === 'SCORING' || (round && round.settled);

    // Auto-switch to scores view when entering scoring or settled
    if (isScoring && lastPhase !== state.phase) {
      showingScores = true;
    }
    lastPhase = state.phase;

    const trickCarpetEl = document.getElementById('trickCarpet');
    const trickStatusEl = document.getElementById('trickStatus');

    if (!isScoring) {
      roundScorePanel.classList.add('hidden');
      if (trickCarpetEl) trickCarpetEl.classList.remove('hidden');
      if (trickStatusEl) trickStatusEl.classList.remove('hidden');
      if (btnToggleCenterView) btnToggleCenterView.classList.add('hidden');
      return;
    }

    if (btnToggleCenterView) {
      btnToggleCenterView.classList.remove('hidden');
      btnToggleCenterView.textContent = showingScores ? 'Show Trick' : 'Show Scores';
    }

    if (showingScores) {
      roundScorePanel.classList.remove('hidden');
      if (trickCarpetEl) trickCarpetEl.classList.add('hidden');
      if (trickStatusEl) trickStatusEl.classList.add('hidden');
    } else {
      roundScorePanel.classList.add('hidden');
      if (trickCarpetEl) trickCarpetEl.classList.remove('hidden');
      if (trickStatusEl) trickStatusEl.classList.remove('hidden');
    }

    // Populate Teams Summary
    if (scoreTeamsSummary) {
      scoreTeamsSummary.innerHTML = '';
      const teams = (round && round.teamScores) || [];
      if (teams.length > 0) {
        teams.forEach(t => {
          const row = document.createElement('div');
          const isWin = t.thresholdMet;
          row.className = `team-score-row ${isWin ? 'win' : 'loss'}`;
          const membersStr = t.members && t.members.length > 0 ? ` (${t.members.join(', ')})` : '';
          const badgeText = isWin ? 'WIN (45+ pts)' : 'LOSS (<45 pts)';
          const badgeClass = isWin ? 'badge-win' : 'badge-loss';
          row.innerHTML = `
            <div>
              <div class="t-name">${escapeHtml(t.name || 'Team')}<span class="t-members">${escapeHtml(membersStr)}</span></div>
            </div>
            <div class="t-stats">
              <span>${t.cardPoints || 0} / 88 pts</span>
              <span style="font-size: 0.65rem; color: #bdc3c7; margin-left: 4px;">(${t.tricksWon || 0} tricks)</span>
              <span class="t-badge ${badgeClass}">${badgeText}</span>
            </div>
          `;
          scoreTeamsSummary.appendChild(row);
        });
      }
    }

    // Populate Bonuses
    if (scoreBonusesSummary) {
      scoreBonusesSummary.innerHTML = '';
      const bonuses = (round && round.bonusEvaluations) || [];
      if (bonuses.length > 0) {
        bonuses.forEach(b => {
          const pill = document.createElement('span');
          const isDoubler = (b.numberOfDoubleRounds || 0) > 0;
          pill.className = 'bonus-pill' + (isDoubler ? ' triggers-double' : '');
          const bTeam = b.beneficiaryTeam ? ` &rarr; ${escapeHtml(b.beneficiaryTeam)}` : '';
          const doubleBadge = isDoubler ? ` <span style="color:#fcd34d;font-weight:700;">(&times;2 next round)</span>` : '';
          pill.innerHTML = `★ <strong>${escapeHtml(b.bonus || 'Bonus')}</strong>: +${b.awardedGamePoints || 0} pts${bTeam}${doubleBadge}`;
          scoreBonusesSummary.appendChild(pill);
        });
      }
    }

    // Populate Results / Deltas
    if (scoreResultsSummary) {
      scoreResultsSummary.innerHTML = '';
      const results = (round && round.results) || [];
      if (results.length > 0) {
        results.forEach(r => {
          const chip = document.createElement('div');
          chip.className = 'result-chip';
          const delta = r.gamePointsDelta || 0;
          const deltaClass = delta > 0 ? 'positive' : (delta < 0 ? 'negative' : 'zero');
          const deltaSign = delta > 0 ? `+${delta}` : `${delta}`;
          chip.innerHTML = `
            <span class="rc-name">${escapeHtml(r.playerName || r.seat || 'Player')}</span>
            <span class="rc-delta ${deltaClass}">${deltaSign}</span>
          `;
          scoreResultsSummary.appendChild(chip);
        });
      } else if (!round || !round.settled) {
        const notice = document.createElement('div');
        notice.className = 'settle-notice';
        notice.textContent = 'Awaiting settlement rule in Allowed Rules panel';
        scoreResultsSummary.appendChild(notice);
      }
    }
  }

  function renderActions(actions, phase) {
    actionGroups.innerHTML = '';

    const allActions = actions || [];
    const mainActions = allActions.filter(a => !a.isAdvanced);
    const advancedActions = allActions.filter(a => a.isAdvanced);
    const visibleActions = showAdvancedRules ? advancedActions : mainActions;

    if (btnFilterMain) {
      btnFilterMain.textContent = `Main Rules (${new Set(mainActions.map(a => a.ruleName)).size})`;
    }
    if (btnFilterAdvanced) {
      btnFilterAdvanced.textContent = `Advanced / Step Rules (${new Set(advancedActions.map(a => a.ruleName)).size})`;
    }

    if (visibleActions.length === 0) {
      const emptyMsg = document.createElement('div');
      emptyMsg.className = 'no-actions-msg';
      if (!showAdvancedRules && advancedActions.length > 0) {
        emptyMsg.textContent = `No main rules available in current state. (${advancedActions.length} advanced step/simulation rule${advancedActions.length === 1 ? '' : 's'} in "Advanced / Step Rules" tab)`;
      } else if (showAdvancedRules && mainActions.length > 0) {
        emptyMsg.textContent = `No advanced step rules available in current state. (${mainActions.length} main rule${mainActions.length === 1 ? '' : 's'} in "Main Rules" tab)`;
      } else {
        emptyMsg.textContent = 'No matching Henshin rules available in current state.';
      }
      actionGroups.appendChild(emptyMsg);
      return;
    }

    // Group actions by category, then by ruleName within category
    const catGroups = {};
    visibleActions.forEach(a => {
      const cat = a.category || 'Actions';
      if (!catGroups[cat]) catGroups[cat] = {};
      if (!catGroups[cat][a.ruleName]) catGroups[cat][a.ruleName] = [];
      catGroups[cat][a.ruleName].push(a);
    });

    Object.keys(catGroups).forEach(cat => {
      const groupEl = document.createElement('div');
      groupEl.className = 'action-group';

      const ruleNames = Object.keys(catGroups[cat]);
      const titleEl = document.createElement('div');
      titleEl.className = 'group-title';
      titleEl.textContent = `${cat} (${ruleNames.length} ${ruleNames.length === 1 ? 'rule' : 'rules'})`;
      groupEl.appendChild(titleEl);

      const listEl = document.createElement('div');
      listEl.className = 'group-actions';

      ruleNames.forEach(ruleName => {
        const variants = catGroups[cat][ruleName];
        if (variants.length === 1) {
          // Single-variant rule: compact single-click button
          const act = variants[0];
          const btn = document.createElement('button');
          btn.className = `action-btn ${getActionButtonClass(act.category)}`;
          btn.dataset.ruleName = act.ruleName;
          btn.dataset.actionId = act.id;
          btn.innerHTML = `
            <span>${escapeHtml(act.label)}</span>
            <span class="rule-tag">${escapeHtml(act.ruleName)}</span>
          `;
          btn.addEventListener('click', () => {
            applyAction(act.id, act.params);
          });
          listEl.appendChild(btn);
        } else {
          // Multi-variant rule: grouped rule card with dropdown selectors and Apply button
          const cardEl = createMultiVariantCard(ruleName, variants);
          listEl.appendChild(cardEl);
        }
      });

      groupEl.appendChild(listEl);
      actionGroups.appendChild(groupEl);
    });
  }

  function createMultiVariantCard(ruleName, variants) {
    const cardEl = document.createElement('div');
    cardEl.className = 'rule-card';

    // Header
    const headerEl = document.createElement('div');
    headerEl.className = 'rule-card-header';
    headerEl.innerHTML = `
      <span class="rule-card-title">${escapeHtml(formatRuleTitle(ruleName))}</span>
      <span class="rule-badge">${variants.length} options</span>
    `;
    cardEl.appendChild(headerEl);

    // Identify varying attribute keys
    const allKeys = new Set();
    variants.forEach(v => {
      if (v.attributes) {
        Object.keys(v.attributes).forEach(k => allKeys.add(k));
      }
    });

    const preferredOrder = ['seat', 'player', 'contract', 'bonus', 'suit', 'card', 'calledCard', 'rank', 'trick', 'allegiance'];
    const varyingKeys = [];
    preferredOrder.forEach(k => {
      if (allKeys.has(k)) {
        const distinctVals = new Set(variants.map(v => v.attributes && v.attributes[k]).filter(Boolean));
        if (distinctVals.size > 1) {
          varyingKeys.push(k);
        }
      }
    });
    allKeys.forEach(k => {
      if (!preferredOrder.includes(k)) {
        const distinctVals = new Set(variants.map(v => v.attributes && v.attributes[k]).filter(Boolean));
        if (distinctVals.size > 1 && !varyingKeys.includes(k)) {
          varyingKeys.push(k);
        }
      }
    });

    if (varyingKeys.length === 0) {
      varyingKeys.push('label');
      variants.forEach(v => {
        if (!v.attributes) v.attributes = {};
        v.attributes['label'] = v.label;
      });
    }

    // Current selection map
    const currentSelection = {};

    // Selectors container
    const selectorsContainer = document.createElement('div');
    selectorsContainer.className = 'rule-card-selectors';

    const selectElements = {};

    varyingKeys.forEach(k => {
      const group = document.createElement('div');
      group.className = 'selector-group';

      const label = document.createElement('label');
      label.className = 'selector-label';
      label.textContent = formatAttributeLabel(k);

      const select = document.createElement('select');
      select.className = 'selector-dropdown';
      select.setAttribute('data-key', k);

      group.appendChild(label);
      group.appendChild(select);
      selectorsContainer.appendChild(group);

      selectElements[k] = select;
    });

    cardEl.appendChild(selectorsContainer);

    // Footer with selection label and Apply button
    const footerEl = document.createElement('div');
    footerEl.className = 'rule-card-footer';

    const selectionLabelEl = document.createElement('span');
    selectionLabelEl.className = 'rule-selection-label';

    const btnApply = document.createElement('button');
    btnApply.className = 'btn-apply';
    btnApply.textContent = 'Apply';

    footerEl.appendChild(selectionLabelEl);
    footerEl.appendChild(btnApply);
    cardEl.appendChild(footerEl);

    // Cascading update logic
    function updateDropdowns(fromIndex) {
      for (let i = fromIndex; i < varyingKeys.length; i++) {
        const key = varyingKeys[i];
        // Filter variants matching selections before index i
        const matching = variants.filter(v => {
          for (let m = 0; m < i; m++) {
            const prevKey = varyingKeys[m];
            if (v.attributes && v.attributes[prevKey] !== currentSelection[prevKey]) {
              return false;
            }
          }
          return true;
        });

        const validOpts = Array.from(new Set(matching.map(v => v.attributes && v.attributes[key]).filter(Boolean)));

        const select = selectElements[key];
        select.innerHTML = '';
        validOpts.forEach(opt => {
          const optEl = document.createElement('option');
          optEl.value = opt;
          optEl.textContent = opt;
          select.appendChild(optEl);
        });

        if (validOpts.includes(currentSelection[key])) {
          select.value = currentSelection[key];
        } else if (validOpts.length > 0) {
          currentSelection[key] = validOpts[0];
          select.value = validOpts[0];
        } else {
          currentSelection[key] = '';
        }
      }

      // Update active selection label
      const activeVariant = variants.find(v => {
        return varyingKeys.every(k => v.attributes && v.attributes[k] === currentSelection[k]);
      }) || variants[0];

      if (activeVariant) {
        selectionLabelEl.textContent = activeVariant.label;
        selectionLabelEl.title = activeVariant.label;
      }
    }

    // Attach change listeners
    varyingKeys.forEach((k, idx) => {
      const select = selectElements[k];
      select.addEventListener('change', () => {
        currentSelection[k] = select.value;
        updateDropdowns(idx + 1);
      });
    });

    // Initial population from index 0
    updateDropdowns(0);

    // Apply button handler
    btnApply.addEventListener('click', () => {
      const chosen = variants.find(v => {
        return varyingKeys.every(k => v.attributes && v.attributes[k] === currentSelection[k]);
      }) || variants[0];

      if (chosen) {
        applyAction(chosen.id, chosen.params);
      }
    });

    return cardEl;
  }

  function formatAttributeLabel(key) {
    if (!key) return '';
    switch (key.toLowerCase()) {
      case 'calledcard': return 'Called Card';
      case 'tricknum': return 'Trick';
      case 'allegiancename': return 'Allegiance';
      default: return key.charAt(0).toUpperCase() + key.slice(1);
    }
  }

  function formatRuleTitle(ruleName) {
    if (!ruleName) return '';
    const friendlyNames = {
      'playLeadStandard': 'Lead Standard Card',
      'playSpecificLead': 'Lead Specific Card',
      'playFollowSuit': 'Follow Suit',
      'playFollowTrump': 'Play Trump (Trumpfzwang)',
      'playFollowDiscard': 'Discard (Tarockzwang)',
      'playSpecificFollow': 'Play Specific Follow',
      'dealCardRoundRobin': 'Step 3: Deal Card to Active Player\'s Hand',
      'dealSpecificCard': 'Deal Specific Card',
      'bidCall': 'Bid: Call Partner Card',
      'bidContract': 'Bid: Announce Contract',
      'overbidContract': 'Overbid Higher Contract',
      'announceBonus': 'Announce Bonus',
      'announceBonusDazu': 'Announce Bonus Dazu',
      'announceBonusDagegen': 'Announce Bonus Dagegen',
      'kontraBonus': 'Kontra Bonus',
      'tallyPlayedCardPoints': 'Tally Trick Card Points',
      'initPlayerResult': 'Initialize Player Result',
      'checkOptionalSingleHonor': 'Check Single Honor',
      'transitionToScoringPhase': 'Transition to Scoring Phase',
      'runScoringAndSettlementSim': 'Score & Settle Round (All Steps)',
      'settleResults1v3Win': 'Settle 1v3: Soloist Win (+12/-4)',
      'settleResults1v3Loss': 'Settle 1v3: Soloist Loss (-12/+4)',
      'settleResults2v2Win': 'Settle 2v2: Declarer Win (+4/-4)',
      'settleResults2v2Loss': 'Settle 2v2: Declarer Loss (-4/+4)'
    };
    if (friendlyNames[ruleName]) return friendlyNames[ruleName];
    return ruleName
      .replace(/([A-Z])/g, ' $1')
      .replace(/^./, str => str.toUpperCase())
      .trim();
  }

  function renderHistory(history) {
    historyList.innerHTML = '';
    historyCount.textContent = history.length;

    if (history.length === 0) {
      const empty = document.createElement('div');
      empty.className = 'history-empty';
      empty.textContent = 'No rules applied yet.';
      historyList.appendChild(empty);
      return;
    }

    history.forEach((entry, idx) => {
      const item = document.createElement('div');
      item.className = 'history-item';
      item.innerHTML = `<span class="history-num">${idx + 1}.</span> <span>${escapeHtml(entry)}</span>`;
      historyList.appendChild(item);
    });

    historyList.scrollTop = historyList.scrollHeight;
  }

  // --- Utility Helpers ---

  function getSuitSymbol(suit) {
    if (!suit) return '★';
    switch (suit.toLowerCase()) {
      case 'hearts': return '♥';
      case 'diamonds': return '♦';
      case 'spades': return '♠';
      case 'clubs': return '♣';
      case 'tarock': return '★';
      default: return suit.substring(0, 1);
    }
  }

  function getShortRank(name, suit) {
    if (!name) return '?';
    if (suit && suit.toLowerCase() === 'tarock') {
      if (name === 'I (Pagat)') return 'I';
      return name;
    }
    switch (name.toLowerCase()) {
      case 'king': return 'K';
      case 'queen': return 'Q';
      case 'knight': return 'C';
      case 'jack': return 'J';
      default: return name;
    }
  }

  function getTeamClass(teamName) {
    if (!teamName) return '';
    const t = teamName.toLowerCase();
    if (t.includes('declarer')) return 'team-declarer';
    if (t.includes('opponent')) return 'team-opponents';
    if (t.includes('solo')) return 'team-solo';
    if (t.includes('defender')) return 'team-defenders';
    return '';
  }

  function getActionButtonClass(cat) {
    if (!cat) return '';
    switch (cat) {
      case 'Legal Plays': return 'btn-play-card';
      case 'Bidding Choices': return 'btn-bidding';
      case 'Declarations & Kontra': return 'btn-declarations';
      case 'Phase Transitions': return 'btn-transitions';
      case 'Trick Simulation': return 'btn-trick-sim';
      default: return '';
    }
  }

  function capitalize(str) {
    if (!str) return '';
    return str.charAt(0).toUpperCase() + str.slice(1);
  }

  function escapeHtml(str) {
    if (!str) return '';
    return String(str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#039;');
  }

  // --- Event Listeners ---

  btnNew.addEventListener('click', resetNew);
  btnUndo.addEventListener('click', undoLast);
  btnSave.addEventListener('click', saveScenario);
  btnRefresh.addEventListener('click', refreshAll);

  btnLoadModal.addEventListener('click', () => {
    scenarioModal.classList.remove('hidden');
  });

  btnCloseModal.addEventListener('click', () => {
    scenarioModal.classList.add('hidden');
  });

  scenarioModal.addEventListener('click', (e) => {
    if (e.target === scenarioModal) {
      scenarioModal.classList.add('hidden');
    }
  });

  document.querySelectorAll('.btn-preset').forEach(btn => {
    btn.addEventListener('click', () => {
      const path = btn.getAttribute('data-path');
      if (path) {
        loadScenario(path);
      }
    });
  });

  btnCustomLoad.addEventListener('click', () => {
    const val = customPathInput.value.trim();
    if (val) {
      loadScenario(val);
    }
  });

  if (btnToggleCenterView) {
    btnToggleCenterView.addEventListener('click', () => {
      showingScores = !showingScores;
      if (currentGameState) {
        renderRoundScoreBreakdown(currentGameState, currentGameState.round);
      }
    });
  }

  if (btnFilterMain && btnFilterAdvanced) {
    btnFilterMain.addEventListener('click', () => {
      showAdvancedRules = false;
      btnFilterMain.classList.add('active');
      btnFilterAdvanced.classList.remove('active');
      renderActions(currentActions, currentPhase);
    });

    btnFilterAdvanced.addEventListener('click', () => {
      showAdvancedRules = true;
      btnFilterAdvanced.classList.add('active');
      btnFilterMain.classList.remove('active');
      renderActions(currentActions, currentPhase);
    });
  }

  // Initial load
  refreshAll();
})();
