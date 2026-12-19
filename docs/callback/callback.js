// Ritorno OAuth di Paper XC40. Legge code/state (oppure error) dalla barra degli indirizzi e li
// passa all'app con un intent Android. Non salva nulla e non invia nulla ad altri siti.
(function () {
  'use strict';

  var search = window.location.search || '';
  var params = new URLSearchParams(search);
  var hasCode = params.has('code');
  var error = params.get('error');

  // Toglie code e state dalla cronologia del browser: servono solo all'app.
  if (search && window.history && window.history.replaceState) {
    window.history.replaceState(null, '', window.location.pathname);
  }

  var back = document.getElementById('back');
  var msgOk = document.getElementById('msg-ok');
  var msgError = document.getElementById('msg-error');
  var msgEmpty = document.getElementById('msg-empty');
  var statusText = document.getElementById('status-text');
  var specCode = document.getElementById('spec-code');

  if (!hasCode && !error) {
    document.body.setAttribute('data-state', 'empty');
    statusText.textContent = 'NESSUN ACCESSO IN CORSO';
    specCode.textContent = 'ASSENTE';
    msgOk.hidden = true;
    msgEmpty.hidden = false;
    back.hidden = true;
    document.querySelector('.hint').hidden = true;
    return;
  }

  var intentUrl = 'intent://oauth' + search +
    '#Intent;scheme=paperxc40;package=it.diegoleva.paperlauncher;end';
  back.href = intentUrl;

  if (error) {
    var description = params.get('error_description');
    document.body.setAttribute('data-state', 'error');
    statusText.textContent = 'ACCESSO NON RIUSCITO';
    specCode.textContent = 'NON RICEVUTO';
    msgOk.hidden = true;
    msgError.hidden = false;
    msgError.textContent = (description || error);
  }

  // Chrome a volte blocca l'apertura senza un tocco: il pulsante resta comunque visibile.
  window.location.replace(intentUrl);
})();
