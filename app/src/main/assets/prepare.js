// Opens the nol form on RTA's page and fills in the tag ID. The person taps Search themselves.
(function (tag) {
  var input = document.getElementById('nolTagId');
  if (!input) return false;
  var box = input.closest('.h23_widget');
  if (input.offsetParent === null) box.click();
  input.value = tag;
  setTimeout(function () { box.scrollIntoView({ block: 'center' }); }, 600);
  return true;
})
